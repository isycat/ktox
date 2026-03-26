package com.isycat.ktox.cpp.gradle

import com.isycat.ktox.annotations.LanguageType
import com.isycat.ktox.cpp.CPP
import com.isycat.ktox.core.gradle.KtoxTranspileTask
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.Input
import org.gradle.work.DisableCachingByDefault
import org.gradle.workers.WorkQueue
import java.io.File

@DisableCachingByDefault(because = "Transpilation depends on the Kotlin compiler environment and classpath, not just the declared inputs")
abstract class TranspileKotlinToCppTask : KtoxTranspileTask() {

    override val languageType: LanguageType = LanguageType.CPP
    override val outputFileExtension: String = "hpp"

    @get:Input
    abstract val includePackages: ListProperty<String>

    @get:Input
    abstract val skipIncludePackages: SetProperty<String>

    @get:Input
    abstract val copyKtoxLib: Property<Boolean>

    override fun submitWork(
        workQueue: WorkQueue,
        allSourceFiles: Set<File>,
        changedFiles: Set<File>,
        removedFiles: Set<File>,
        incremental: Boolean,
    ) {
        workQueue.submit(TranspileCppWorkAction::class.java) { p ->
            p.allSourceFiles.from(allSourceFiles)
            p.changedFiles.from(changedFiles)
            p.removedFiles.from(removedFiles)
            p.incremental.set(incremental)
            p.sourceDirectories.from(sourceDirectories)
            p.classpath.from(classpath)
            p.outputDirectory.set(outputDirectory)
            p.libraryResourcesDirectory.set(libraryResourcesDirectory)
            p.rootNamespace.set(rootNamespace)
            p.languageId.set(LanguageType.CPP.id)
            p.outputFileExtension.set("hpp")
            p.temporaryDirPath.set(temporaryDir.absolutePath)
            p.includePackages.set(includePackages)
            p.skipIncludePackages.set(skipIncludePackages)
            p.copyKtoxLib.set(copyKtoxLib)
        }
    }
}

