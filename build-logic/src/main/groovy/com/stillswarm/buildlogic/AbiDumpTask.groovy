package com.stillswarm.buildlogic

import org.gradle.api.DefaultTask
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault

@DisableCachingByDefault(because = "Writes tracked API snapshot into project source directory")
abstract class AbiDumpTask extends DefaultTask {
    @InputFile
    @PathSensitive(PathSensitivity.NONE)
    abstract RegularFileProperty getAarFile()

    @OutputFile
    abstract RegularFileProperty getApiFile()

    @TaskAction
    void dump() {
        File out = getApiFile().get().asFile
        out.parentFile.mkdirs()
        out.text = AbiExtractor.extractFromAar(getAarFile().get().asFile)
    }
}
