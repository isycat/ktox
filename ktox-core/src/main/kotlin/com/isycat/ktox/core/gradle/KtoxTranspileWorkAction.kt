package com.isycat.ktox.core.gradle

import org.gradle.workers.WorkAction

/**
 * The [WorkAction] of a transpile task: hands the task's parameters to the [KtoxTranspileWork] class named [work], in
 * a loader that has the Kotlin compiler ([KtoxResidentWorkers]).
 *
 * This class and its subclasses run in the plugin's own class loader, which has none, so they name nothing of it.
 */
abstract class KtoxTranspileWorkAction<P : KtoxTranspileWorkParameters>(
    private val work: String,
    private val parametersType: Class<P>,
) : WorkAction<P> {
    override fun execute() = KtoxResidentWorkers.run(parameters.workerClasspath.files, work, parametersType, parameters)
}
