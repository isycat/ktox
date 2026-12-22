package com.isycat.ktox.core.gradle

import com.isycat.ktox.core.KtoxRunState
import com.isycat.ktox.core.KtoxStableJars
import org.gradle.workers.WorkParameters
import java.io.File
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy
import java.net.URL
import java.net.URLClassLoader

/**
 * One transpile, run in a loader of its own that holds the Kotlin compiler ([KtoxResidentWorkers]). Implementations
 * have a no-argument constructor, and are named to the plugin's side by class name alone.
 */
interface KtoxTranspileWork<P : KtoxTranspileWorkParameters> {
    fun execute(parameters: P)
}

/**
 * Runs transpiles in class loaders that OUTLIVE them, in the Gradle daemon's own JVM.
 *
 * A transpile needs the Kotlin compiler, which the plugin's class loader must not hold ([KtoxPluginSupport]). Gradle's
 * `classLoaderIsolation` answers that with a new loader for every task of every build, and with it a compiler whose
 * every class is loaded, interpreted and compiled again: on a four-core machine more than half of a transpile's CPU
 * was the JIT compiling the Kotlin frontend, and the same transpile took a quarter of the time in a JVM that had run it
 * before. Here a finished transpile's loader waits for the next one.
 *
 * What keeps a kept loader equal to a new one:
 * - **One transpile at a time.** A loader is leased. Transpiles that run together have a loader each, as they had.
 * - **The same classes.** A loader serves only the worker classpath it was built over, by every file's path, size and
 *   time, and only the `ktox.*` system properties it was built under, which the transpiler reads as it initializes. A
 *   classpath entry that is a directory has no such identity, and its loader is closed after the one transpile.
 * - **No program left behind.** Every transpile ends in [KtoxRunState.reset]: what the transpiler remembers for the
 *   JVM's life is about its own runtime, never about a program or its classpath.
 * - **No error left behind.** A loader an [Error] came out of (a stack or heap exhausted, a class that failed to link)
 *   is closed.
 *
 * The loaders hold copies of the jars ([KtoxStableJars]), so nothing on disk is pinned for the daemon's life.
 */
object KtoxResidentWorkers {
    /**
     * Loaders kept for the next transpile. A build transpiles its modules mostly one after another, two at a time where
     * a module has a lua and a JavaScript side; a loader costs the daemon some 50 MB of metaspace.
     */
    private const val MAX_IDLE = 2

    private class Resident(
        /** The classpath's paths: a loader over an earlier state of the same files is of no further use. */
        val paths: List<String>,
        /** Everything its classes depend on; null serves one transpile only. */
        val identity: List<String>?,
        val loader: URLClassLoader,
    )

    /** The idle loaders, the most recently used first: its code is the most compiled. */
    private val idle = ArrayDeque<Resident>()

    /**
     * Runs the [KtoxTranspileWork] class named [work], loaded from [classpath], on [parameters].
     *
     * [parametersType] is the parameters' interface. The work sees it as its own loader's interface of that name, whose
     * getters answer what [parameters]' do, so every getter's type has to be Gradle's or the JDK's.
     */
    fun <P : KtoxTranspileWorkParameters> run(
        classpath: Collection<File>,
        work: String,
        parametersType: Class<P>,
        parameters: P,
    ) {
        val resident = acquire(classpath.toList())
        var reusable = false
        val thread = Thread.currentThread()
        val callersLoader = thread.contextClassLoader
        thread.contextClassLoader = resident.loader
        try {
            val action = resident.loader.loadClass(work).getDeclaredConstructor().newInstance()
            val seen = resident.loader.loadClass(parametersType.name)
            val view =
                Proxy.newProxyInstance(resident.loader, arrayOf(seen)) { _, method, arguments ->
                    unwrapped { parametersType.getMethod(method.name, *method.parameterTypes).invoke(parameters, *(arguments ?: emptyArray())) }
                }
            val execute = resident.loader.loadClass(KtoxTranspileWork::class.java.name).methods.single { it.name == "execute" }
            try {
                unwrapped { execute.invoke(action, view) }
                reusable = true
            } catch (e: Exception) {
                // A program ktox refuses, or a build cancelled: the transpile closed what it opened on the way out.
                reusable = true
                throw e
            } finally {
                val state = resident.loader.loadClass(KtoxRunState::class.java.name)
                unwrapped { state.getMethod("reset").invoke(state.getField("INSTANCE").get(null)) }
            }
        } finally {
            thread.contextClassLoader = callersLoader
            release(resident, reusable)
        }
    }

    private inline fun <T> unwrapped(call: () -> T): T =
        try {
            call()
        } catch (e: InvocationTargetException) {
            throw e.targetException
        }

    private fun acquire(classpath: List<File>): Resident {
        val paths = classpath.map { it.absolutePath }
        val identity = if (classpath.any { it.isDirectory }) null else classpath.map(KtoxStableJars::stamp) + ktoxProperties()
        synchronized(idle) {
            idle.firstOrNull { it.identity != null && it.identity == identity }?.let {
                idle.remove(it)
                return it
            }
            idle.filter { it.paths == paths }.forEach { stale ->
                idle.remove(stale)
                close(stale)
            }
        }
        val urls = classpath.map { (if (isImmutable(it)) it else KtoxStableJars.of(it)).toURI().toURL() }
        return Resident(paths, identity, WorkerLoader(urls.toTypedArray()))
    }

    private fun release(
        resident: Resident,
        reusable: Boolean,
    ) {
        if (!reusable || resident.identity == null) {
            close(resident)
            return
        }
        synchronized(idle) {
            idle.addFirst(resident)
            while (idle.size > MAX_IDLE) close(idle.removeLast())
        }
    }

    private fun close(resident: Resident) {
        runCatching { resident.loader.close() }
    }

    private fun ktoxProperties(): List<String> =
        System
            .getProperties()
            .stringPropertyNames()
            .filter { it.startsWith("ktox.") }
            .sorted()
            .map { "$it=${System.getProperty(it)}" }

    /** Whether [file] is in Gradle's store of downloaded artifacts, whose files are named by content and never rewritten. */
    private fun isImmutable(file: File): Boolean = file.invariantSeparatorsPath.contains("/caches/modules-2/files-2.1/")

    /**
     * The worker's classes, and of the daemon's the Gradle API alone: a plugin's classes, and the Kotlin versions the
     * daemon runs its own scripts on, are not the transpiler's.
     */
    private class WorkerLoader(
        urls: Array<URL>,
    ) : URLClassLoader(urls, GradleApi)

    private object GradleApi : ClassLoader(getPlatformClassLoader()) {
        private val daemon: ClassLoader = WorkParameters::class.java.classLoader
        private val shared = listOf("org.gradle.", "org.slf4j.", "javax.inject.", "groovy.lang.", "org.codehaus.groovy.")

        override fun findClass(name: String): Class<*> =
            if (shared.any(name::startsWith)) daemon.loadClass(name) else throw ClassNotFoundException(name)
    }
}
