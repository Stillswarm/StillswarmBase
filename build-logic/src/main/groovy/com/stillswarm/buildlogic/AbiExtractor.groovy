package com.stillswarm.buildlogic

import kotlin.Metadata
import kotlin.metadata.Attributes
import kotlin.metadata.KmClass
import kotlin.metadata.KmConstructor
import kotlin.metadata.KmFunction
import kotlin.metadata.KmPackage
import kotlin.metadata.KmProperty
import kotlin.metadata.Visibility
import kotlin.metadata.jvm.JvmExtensionsKt
import kotlin.metadata.jvm.JvmFieldSignature
import kotlin.metadata.jvm.JvmMetadataUtil
import kotlin.metadata.jvm.JvmMethodSignature
import kotlin.metadata.jvm.KotlinClassMetadata
import org.objectweb.asm.AnnotationVisitor
import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.FieldVisitor
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes
import org.objectweb.asm.Type

import java.io.File
import java.util.TreeMap
import java.util.TreeSet
import java.util.zip.ZipFile

/**
 * Extracts a deterministic text representation of public/protected ABI declarations
 * from an Android library AAR's classes.jar, honoring Kotlin @Metadata visibilities
 * so Kotlin `internal` declarations and compiler-generated synthetic classes are excluded.
 */
class AbiExtractor {
    private static final String KOTLIN_METADATA_DESC = "Lkotlin/Metadata;"

    static String extractFromAar(File aarFile) {
        Map<String, List<String>> classes = new TreeMap<>()
        ZipFile aarZip = new ZipFile(aarFile)
        try {
            def classesEntry = aarZip.getEntry("classes.jar")
            if (classesEntry == null) {
                return ""
            }
            File tempJar = File.createTempFile("abi-classes-", ".jar")
            tempJar.deleteOnExit()
            aarZip.getInputStream(classesEntry).withStream { input ->
                tempJar.withOutputStream { output -> output << input }
            }
            ZipFile jarZip = new ZipFile(tempJar)
            try {
                jarZip.entries().each { entry ->
                    if (!entry.directory && entry.name.endsWith(".class")) {
                        jarZip.getInputStream(entry).withStream { classStream ->
                            parseClass(classStream.bytes, classes)
                        }
                    }
                }
            } finally {
                jarZip.close()
                tempJar.delete()
            }
        } finally {
            aarZip.close()
        }

        StringBuilder sb = new StringBuilder()
        classes.each { classHeader, members ->
            sb.append(classHeader).append(" {\n")
            members.each { member ->
                sb.append("\t").append(member).append("\n")
            }
            sb.append("}\n\n")
        }
        return sb.toString()
    }

    private static boolean isPublicOrProtectedKotlin(Visibility vis) {
        return vis == Visibility.PUBLIC || vis == Visibility.PROTECTED
    }

    private static boolean isAnonymousOrSyntheticName(String internalName, String simpleName) {
        if (simpleName == "R" || simpleName.startsWith("R\$") || simpleName == "BuildConfig" || simpleName == "package-info") {
            return true
        }
        if (simpleName.startsWith("ComposableSingletons\$") || simpleName.endsWith("\$WhenMappings")) {
            return true
        }
        if (internalName.contains("\$\$inlined\$")) {
            return true
        }
        String[] dollarParts = internalName.split('\\$')
        for (int i = 1; i < dollarParts.length; i++) {
            String seg = dollarParts[i]
            if (seg.length() > 0 && Character.isDigit(seg.charAt(0))) {
                return true
            }
        }
        return false
    }

    private static void collectHiddenSignaturesFromPackage(
        KmPackage pkg,
        Set<String> hiddenMethods,
        Set<String> hiddenFields
    ) {
        pkg.functions.each { KmFunction fn ->
            if (!isPublicOrProtectedKotlin(Attributes.getVisibility(fn))) {
                JvmMethodSignature sig = JvmExtensionsKt.getSignature(fn)
                if (sig != null) hiddenMethods.add(sig.name + sig.descriptor)
            }
        }
        pkg.properties.each { KmProperty prop ->
            boolean propVisible = isPublicOrProtectedKotlin(Attributes.getVisibility(prop))
            JvmMethodSignature getterSig = JvmExtensionsKt.getGetterSignature(prop)
            if (getterSig != null && (!propVisible || !isPublicOrProtectedKotlin(Attributes.getVisibility(prop.getter)))) {
                hiddenMethods.add(getterSig.name + getterSig.descriptor)
            }
            JvmMethodSignature setterSig = JvmExtensionsKt.getSetterSignature(prop)
            if (setterSig != null) {
                boolean setterVisible = propVisible && prop.setter != null && isPublicOrProtectedKotlin(Attributes.getVisibility(prop.setter))
                if (!setterVisible) hiddenMethods.add(setterSig.name + setterSig.descriptor)
            }
            JvmFieldSignature fieldSig = JvmExtensionsKt.getFieldSignature(prop)
            if (fieldSig != null && !propVisible) {
                hiddenFields.add(fieldSig.name + ":" + fieldSig.descriptor)
            }
            JvmMethodSignature synthMethod = JvmExtensionsKt.getSyntheticMethodForAnnotations(prop)
            if (synthMethod != null && !propVisible) {
                hiddenMethods.add(synthMethod.name + synthMethod.descriptor)
            }
        }
    }

    private static void parseClass(byte[] bytecode, Map<String, List<String>> classes) {
        ClassReader reader = new ClassReader(bytecode)
        String internalName = reader.className
        String simpleName = internalName.contains("/") ? internalName.substring(internalName.lastIndexOf('/') + 1) : internalName
        if (isAnonymousOrSyntheticName(internalName, simpleName)) {
            return
        }

        Integer metaKind = null
        int[] metaVersion = null
        List<String> metaD1 = null
        List<String> metaD2 = null
        String metaXs = null
        String metaPn = null
        Integer metaXi = null

        String classHeader = null
        boolean jvmVisibleClass = false
        List<Map<String, Object>> rawFields = []
        List<Map<String, Object>> rawMethods = []

        reader.accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            void visit(int version, int access, String name, String signature, String superName, String[] interfaces) {
                boolean isPublicOrProtected = (access & (Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED)) != 0
                boolean isSynthetic = (access & Opcodes.ACC_SYNTHETIC) != 0
                if (!isPublicOrProtected || isSynthetic) {
                    jvmVisibleClass = false
                    return
                }
                jvmVisibleClass = true
                StringBuilder hdr = new StringBuilder()
                hdr.append(classModifiers(access))
                hdr.append(classKind(access)).append(" ")
                hdr.append(name.replace('/', '.'))
                if (superName != null && superName != "java/lang/Object" && superName != "java/lang/Enum") {
                    hdr.append(" : ").append(superName.replace('/', '.'))
                }
                if (interfaces != null && interfaces.length > 0) {
                    String ifaces = interfaces.collect { it.replace('/', '.') }.sort().join(", ")
                    hdr.append(superName != null && superName != "java/lang/Object" && superName != "java/lang/Enum" ? ", " : " : ")
                    hdr.append(ifaces)
                }
                classHeader = hdr.toString()
            }

            @Override
            AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
                if (descriptor != KOTLIN_METADATA_DESC) return null
                return new AnnotationVisitor(Opcodes.ASM9) {
                    @Override
                    void visit(String name, Object value) {
                        if (name == "k") metaKind = (Integer) value
                        else if (name == "mv") metaVersion = (int[]) value
                        else if (name == "xs") metaXs = (String) value
                        else if (name == "pn") metaPn = (String) value
                        else if (name == "xi") metaXi = (Integer) value
                    }

                    @Override
                    AnnotationVisitor visitArray(String name) {
                        List<String> target = []
                        if (name == "d1") metaD1 = target
                        else if (name == "d2") metaD2 = target
                        return new AnnotationVisitor(Opcodes.ASM9) {
                            @Override
                            void visit(String elemName, Object value) {
                                if (value instanceof String) target.add((String) value)
                            }
                        }
                    }
                }
            }

            @Override
            FieldVisitor visitField(int access, String name, String descriptor, String signature, Object value) {
                if (!jvmVisibleClass) return null
                if ((access & (Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED)) == 0) return null
                if ((access & Opcodes.ACC_SYNTHETIC) != 0) return null
                rawFields.add([access: access, name: name, descriptor: descriptor])
                return null
            }

            @Override
            MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
                if (!jvmVisibleClass) return null
                if ((access & (Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED)) == 0) return null
                if ((access & (Opcodes.ACC_SYNTHETIC | Opcodes.ACC_BRIDGE)) != 0) return null
                if (name == "<clinit>") return null
                rawMethods.add([access: access, name: name, descriptor: descriptor])
                return null
            }
        }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES)

        if (!jvmVisibleClass || classHeader == null) {
            return
        }

        Set<String> hiddenMethods = new HashSet<>()
        Set<String> hiddenFields = new HashSet<>()
        boolean isFileFacade = false

        if (metaKind != null) {
            Metadata metadata = JvmMetadataUtil.Metadata(
                metaKind,
                metaVersion ?: new int[0],
                (metaD1 ?: []) as String[],
                (metaD2 ?: []) as String[],
                metaXs ?: "",
                metaPn ?: "",
                metaXi ?: 0
            )
            KotlinClassMetadata kcm = KotlinClassMetadata.readLenient(metadata)
            if (kcm instanceof KotlinClassMetadata.SyntheticClass) {
                return
            } else if (kcm instanceof KotlinClassMetadata.Class) {
                KmClass kmClass = kcm.kmClass
                if (!isPublicOrProtectedKotlin(Attributes.getVisibility(kmClass))) {
                    return
                }
                kmClass.constructors.each { KmConstructor ctor ->
                    if (!isPublicOrProtectedKotlin(Attributes.getVisibility(ctor))) {
                        JvmMethodSignature sig = JvmExtensionsKt.getSignature(ctor)
                        if (sig != null) hiddenMethods.add(sig.name + sig.descriptor)
                    }
                }
                kmClass.functions.each { KmFunction fn ->
                    if (!isPublicOrProtectedKotlin(Attributes.getVisibility(fn))) {
                        JvmMethodSignature sig = JvmExtensionsKt.getSignature(fn)
                        if (sig != null) hiddenMethods.add(sig.name + sig.descriptor)
                    }
                }
                kmClass.properties.each { KmProperty prop ->
                    boolean propVisible = isPublicOrProtectedKotlin(Attributes.getVisibility(prop))
                    JvmMethodSignature getterSig = JvmExtensionsKt.getGetterSignature(prop)
                    if (getterSig != null && (!propVisible || !isPublicOrProtectedKotlin(Attributes.getVisibility(prop.getter)))) {
                        hiddenMethods.add(getterSig.name + getterSig.descriptor)
                    }
                    JvmMethodSignature setterSig = JvmExtensionsKt.getSetterSignature(prop)
                    if (setterSig != null) {
                        boolean setterVisible = propVisible && prop.setter != null && isPublicOrProtectedKotlin(Attributes.getVisibility(prop.setter))
                        if (!setterVisible) hiddenMethods.add(setterSig.name + setterSig.descriptor)
                    }
                    JvmFieldSignature fieldSig = JvmExtensionsKt.getFieldSignature(prop)
                    if (fieldSig != null && !propVisible) {
                        hiddenFields.add(fieldSig.name + ":" + fieldSig.descriptor)
                    }
                    JvmMethodSignature synthMethod = JvmExtensionsKt.getSyntheticMethodForAnnotations(prop)
                    if (synthMethod != null && !propVisible) {
                        hiddenMethods.add(synthMethod.name + synthMethod.descriptor)
                    }
                }
            } else if (kcm instanceof KotlinClassMetadata.FileFacade) {
                isFileFacade = true
                collectHiddenSignaturesFromPackage(kcm.kmPackage, hiddenMethods, hiddenFields)
            } else if (kcm instanceof KotlinClassMetadata.MultiFileClassPart) {
                isFileFacade = true
                collectHiddenSignaturesFromPackage(kcm.kmPackage, hiddenMethods, hiddenFields)
            }
        }

        Set<String> members = new TreeSet<>()
        rawFields.each { f ->
            String fname = (String) f.name
            String fdesc = (String) f.descriptor
            if (hiddenFields.contains(fname + ":" + fdesc)) return
            if (fname.contains('$') && fname != '$stable') return
            StringBuilder sb = new StringBuilder()
            sb.append(memberModifiers((int) f.access))
            sb.append("field ").append(Type.getType(fdesc).className).append(" ").append(fname)
            members.add(sb.toString())
        }
        rawMethods.each { m ->
            String mname = (String) m.name
            String mdesc = (String) m.descriptor
            if (hiddenMethods.contains(mname + mdesc)) return
            if (mname.contains('$')) return
            Type methodType = Type.getMethodType(mdesc)
            String params = methodType.argumentTypes.collect { it.className }.join(", ")
            StringBuilder sb = new StringBuilder()
            sb.append(memberModifiers((int) m.access))
            if (mname == "<init>") {
                sb.append("constructor (").append(params).append(")")
            } else {
                sb.append("fun ").append(mname).append("(").append(params).append("): ")
                sb.append(methodType.returnType.className)
            }
            members.add(sb.toString())
        }

        if (isFileFacade && members.isEmpty()) {
            return
        }

        classes.put(classHeader, new ArrayList<>(members))
    }

    private static String classModifiers(int access) {
        StringBuilder sb = new StringBuilder()
        if ((access & Opcodes.ACC_PUBLIC) != 0) sb.append("public ")
        else if ((access & Opcodes.ACC_PROTECTED) != 0) sb.append("protected ")
        if ((access & Opcodes.ACC_INTERFACE) == 0 && (access & Opcodes.ACC_ABSTRACT) != 0) sb.append("abstract ")
        if ((access & Opcodes.ACC_FINAL) != 0 && (access & Opcodes.ACC_ENUM) == 0) sb.append("final ")
        return sb.toString()
    }

    private static String classKind(int access) {
        if ((access & Opcodes.ACC_ANNOTATION) != 0) return "annotation"
        if ((access & Opcodes.ACC_INTERFACE) != 0) return "interface"
        if ((access & Opcodes.ACC_ENUM) != 0) return "enum"
        return "class"
    }

    private static String memberModifiers(int access) {
        StringBuilder sb = new StringBuilder()
        if ((access & Opcodes.ACC_PUBLIC) != 0) sb.append("public ")
        else if ((access & Opcodes.ACC_PROTECTED) != 0) sb.append("protected ")
        if ((access & Opcodes.ACC_STATIC) != 0) sb.append("static ")
        if ((access & Opcodes.ACC_ABSTRACT) != 0) sb.append("abstract ")
        if ((access & Opcodes.ACC_FINAL) != 0) sb.append("final ")
        return sb.toString()
    }
}
