package com.isycat.ktox.cpp.gradle

import com.isycat.ktox.core.LanguageType
import com.isycat.ktox.core.gradle.KtoxTranspileTask
import com.isycat.ktox.cpp.CPP
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.Input
import org.gradle.work.DisableCachingByDefault
import org.gradle.workers.WorkQueue
import java.io.File

@DisableCachingByDefault(
    because = "Transpilation depends on the Kotlin compiler environment and classpath, not just the declared inputs",
)
abstract class TranspileKotlinToCppTask : KtoxTranspileTask() {
    override val languageType: LanguageType = LanguageType.CPP
    override val outputFileExtension: String = "hpp"

    @get:Input
    abstract val skipIncludePackages: SetProperty<String>

    override fun submitWork(
        workQueue: WorkQueue,
        allSourceFiles: Set<File>,
        changedFiles: Set<File>,
        removedFiles: Set<File>,
        incremental: Boolean,
    ) {
        workQueue.submit(TranspileCppWorkAction::class.java) { p ->
            p.workerClasspath.from(workerClasspath)
            p.allSourceFiles.from(allSourceFiles)
            p.changedFiles.from(changedFiles)
            p.removedFiles.from(removedFiles)
            p.incremental.set(incremental)
            p.sourceDirectories.from(sourceDirectories)
            p.classpath.from(classpath)
            p.outputDirectory.set(outputDirectory)
            p.libraryResourcesDirectory.set(libraryResourcesDirectory)
            p.rootNamespace.set(rootNamespace)
            p.includePackages.set(includePackages)
            p.copyKtoxLib.set(copyKtoxLib)
            p.treatAllAsLibrarySource.set(treatAllAsLibrarySource)
            p.failOnUnsupported.set(failOnUnsupported)
            p.languageId.set(LanguageType.CPP.id)
            p.outputFileExtension.set("hpp")
            p.temporaryDirPath.set(temporaryDir.absolutePath)
            p.incrementalStateDirectory.set(incrementalStateDirectory)
            p.skipIncludePackages.set(skipIncludePackages)
        }
    }
}
