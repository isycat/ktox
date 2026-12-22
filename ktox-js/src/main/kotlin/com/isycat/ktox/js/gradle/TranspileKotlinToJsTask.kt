package com.isycat.ktox.js.gradle

import com.isycat.ktox.core.LanguageType
import com.isycat.ktox.core.gradle.KtoxTranspileTask
import com.isycat.ktox.js.JS
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.Input
import org.gradle.workers.WorkQueue
import java.io.File

// CACHEABLE for the same reason as TranspileKotlinToLuaTask: deterministic emission,
// so clean builds restore from the build cache.
@org.gradle.api.tasks.CacheableTask
abstract class TranspileKotlinToJsTask : KtoxTranspileTask() {
    override val languageType: LanguageType = LanguageType.JS
    override val outputFileExtension: String = "js"

    @get:Input
    abstract val skipImportPackages: SetProperty<String>

    /** When `true`, use the V8 target file transpiler (no module imports). Defaults to `false`. */
    @get:Input
    abstract val useV8Target: Property<Boolean>

    /**
     * JS function name emitted for Kotlin's `println(...)`.
     * Defaults to `console.log`.
     * Consumer plugins override it for their environment.
     */
    @get:Input
    abstract val printlnFunctionName: Property<String>

    /**
     * JS function name emitted for Kotlin's `print(...)`.
     * Defaults to `process.stdout.write`.
     * Consumer plugins override it for their environment.
     */
    @get:Input
    abstract val printFunctionName: Property<String>

    /**
     * When `true`, emit ES2020+ `?.` optional-chaining syntax for safe calls.
     * When `false` (the default), emit ternary expressions for pre-ES2020 compatibility.
     * Consumers targeting older embedded V8s (no optional chaining) set this to `false`.
     */
    @get:Input
    abstract val useOptionalChaining: Property<Boolean>

    /**
     * Extra companion library base names (without extension) to always copy into the
     * output directory when [copyKtoxLib] is `true`, regardless of source content.
     *
     * Populated by consumer plugins with their environment's companion libs.  Plain
     * `ktox-js` / `ktox-js-v8` projects leave this empty so that no environment-specific
     * code is shipped.
     */
    @get:Input
    abstract val additionalCompanionLibs: SetProperty<String>

    override fun submitWork(
        workQueue: WorkQueue,
        allSourceFiles: Set<File>,
        changedFiles: Set<File>,
        removedFiles: Set<File>,
        incremental: Boolean,
    ) {
        workQueue.submit(TranspileJsWorkAction::class.java) { p ->
            p.workerClasspath.from(workerClasspath)
            p.allSourceFiles.from(allSourceFiles)
            p.changedFiles.from(changedFiles)
            p.removedFiles.from(removedFiles)
            p.incremental.set(incremental)
            p.sourceDirectories.from(sourceDirectories)
            p.resolutionSources.from(resolutionSources)
            p.classpath.from(classpath)
            p.outputDirectory.set(outputDirectory)
            p.libraryResourcesDirectory.set(libraryResourcesDirectory)
            p.rootNamespace.set(rootNamespace)
            p.includePackages.set(includePackages)
            p.copyKtoxLib.set(copyKtoxLib)
            p.treatAllAsLibrarySource.set(treatAllAsLibrarySource)
            p.preserveOutputs.set(preserveOutputs)
            p.failOnUnsupported.set(failOnUnsupported)
            p.languageId.set(LanguageType.JS.id)
            p.outputFileExtension.set("js")
            p.temporaryDirPath.set(temporaryDir.absolutePath)
            p.incrementalStateDirectory.set(incrementalStateDirectory)
            p.skipImportPackages.set(skipImportPackages)
            p.useV8Target.set(useV8Target.orElse(false))
            p.printlnFunctionName.set(printlnFunctionName.orElse("console.log"))
            p.printFunctionName.set(printFunctionName.orElse("process.stdout.write"))
            p.useOptionalChaining.set(useOptionalChaining.orElse(false))
            p.additionalCompanionLibs.set(additionalCompanionLibs)
        }
    }
}
