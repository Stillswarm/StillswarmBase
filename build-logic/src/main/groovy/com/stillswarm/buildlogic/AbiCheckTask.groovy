package com.stillswarm.buildlogic

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

@CacheableTask
abstract class AbiCheckTask extends DefaultTask {
    @InputFile
    @PathSensitive(PathSensitivity.NONE)
    abstract RegularFileProperty getAarFile()

    @InputFile
    @PathSensitive(PathSensitivity.NONE)
    abstract RegularFileProperty getApiFile()

    @Input
    abstract Property<String> getModulePath()

    @TaskAction
    void verify() {
        File expectedFile = getApiFile().get().asFile
        if (!expectedFile.exists()) {
            throw new GradleException(
                "Missing API file ${expectedFile.path} for ${getModulePath().get()}. " +
                "Run ./gradlew ${getModulePath().get()}:apiDump and commit the generated file."
            )
        }
        String expected = expectedFile.text.replace("\r\n", "\n").trim()
        String actual = AbiExtractor.extractFromAar(getAarFile().get().asFile).replace("\r\n", "\n").trim()
        if (expected != actual) {
            throw new GradleException(
                "Public ABI mismatch in ${getModulePath().get()}.\n" +
                "If this public API change is intentional, run:\n" +
                "  ./gradlew ${getModulePath().get()}:apiDump\n" +
                "and commit ${expectedFile.name}."
            )
        }
    }
}
