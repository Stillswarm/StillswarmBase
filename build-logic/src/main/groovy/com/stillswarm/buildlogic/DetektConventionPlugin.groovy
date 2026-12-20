package com.stillswarm.buildlogic

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.IgnoreEmptyDirectories
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations

import javax.inject.Inject

/**
 * Runs detekt-cli 1.23.8 in an isolated classpath so it works cleanly with
 * AGP 9.4.1 built-in Kotlin and Gradle 9.6 configuration cache.
 */
class DetektConventionPlugin implements Plugin<Project> {
    @Override
    void apply(Project project) {
        def detektConfig = project.configurations.maybeCreate("detektCli")
        detektConfig.visible = false
        detektConfig.canBeConsumed = false
        detektConfig.canBeResolved = true
        project.dependencies.add("detektCli", "io.gitlab.arturbosch.detekt:detekt-cli:1.23.8")

        def rootDir = project.rootProject.layout.projectDirectory
        def baseConfig = rootDir.file("config/detekt/detekt.yml")
        def libsConfig = rootDir.file("config/detekt/detekt-libraries.yml")

        project.tasks.register("detekt", DetektTask) { task ->
            task.group = "verification"
            task.description = "Run Detekt static analysis on Kotlin sources."
            task.detektClasspath.from(detektConfig)
            task.modulePath.set(project.path)

            def sourceCandidates = [
                "src/main/java",
                "src/main/kotlin",
                "src/test/java",
                "src/test/kotlin",
                "src/androidTest/java",
                "src/androidTest/kotlin",
            ]
            sourceCandidates.each { rel ->
                def dir = project.layout.projectDirectory.dir(rel).asFile
                if (dir.exists()) {
                    task.sourceFiles.from(project.fileTree(dir) { include("**/*.kt", "**/*.kts") })
                }
            }

            task.configFiles.from(baseConfig)
            if (project.path.startsWith(":libraries:")) {
                task.configFiles.from(libsConfig)
            }
            task.sarifReport.set(project.layout.buildDirectory.file("reports/detekt/detekt.sarif"))
            task.txtReport.set(project.layout.buildDirectory.file("reports/detekt/detekt.txt"))
        }
    }
}

@CacheableTask
abstract class DetektTask extends DefaultTask {
    @Inject
    abstract ExecOperations getExecOperations()

    @InputFiles
    @IgnoreEmptyDirectories
    @PathSensitive(PathSensitivity.RELATIVE)
    abstract ConfigurableFileCollection getSourceFiles()

    @InputFiles
    @PathSensitive(PathSensitivity.RELATIVE)
    abstract ConfigurableFileCollection getConfigFiles()

    @Classpath
    abstract ConfigurableFileCollection getDetektClasspath()

    @Input
    abstract Property<String> getModulePath()

    @OutputFile
    abstract RegularFileProperty getSarifReport()

    @OutputFile
    abstract RegularFileProperty getTxtReport()

    @TaskAction
    void runDetekt() {
        def ktFiles = getSourceFiles().files.findAll { it.name.endsWith(".kt") || it.name.endsWith(".kts") }
        def sarif = getSarifReport().get().asFile
        def txt = getTxtReport().get().asFile
        sarif.parentFile.mkdirs()

        if (ktFiles.isEmpty()) {
            sarif.text = "{}"
            txt.text = ""
            return
        }

        def configs = getConfigFiles().files.findAll { it.exists() }.collect { it.absolutePath }.join(",")
        def inputs = ktFiles.collect { it.absolutePath }.join(",")

        def result = getExecOperations().javaexec { spec ->
            spec.classpath = getDetektClasspath()
            spec.mainClass.set("io.gitlab.arturbosch.detekt.cli.Main")
            spec.ignoreExitValue = true
            spec.args(
                "--input", inputs,
                "--config", configs,
                "--build-upon-default-config",
                "--report", "sarif:${sarif.absolutePath}",
                "--report", "txt:${txt.absolutePath}"
            )
        }
        if (result.exitValue != 0) {
            String details = txt.exists() ? txt.text : "Detekt failed with exit code ${result.exitValue}"
            throw new GradleException("Detekt violations in ${getModulePath().get()}:\n${details}")
        }
    }
}
