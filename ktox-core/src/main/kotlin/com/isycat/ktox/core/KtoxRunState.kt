package com.isycat.ktox.core

import org.jetbrains.kotlin.cli.jvm.compiler.KotlinCoreEnvironment
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * What the transpiler's classes remember of the programs they transpile, in fields that live as long as the classes do.
 *
 * A JVM that transpiles one program after another ([com.isycat.ktox.core.gradle.KtoxResidentWorkers]) has to start each
 * from nothing: the jar at a path is another jar after the next build, and a loader closed with its run may share its
 * identity hash with a later one. So such a field is made HERE, which is what lets [reset] empty every one of them. A
 * test holds the rule over the classes of core and ktox-lua, and fails on a map or set a run leaves filled.
 */
object KtoxRunState {
    private val forgetting = CopyOnWriteArrayList<() -> Unit>()

    /** A memo of facts about the classpath, by names and paths. */
    fun <K : Any, V : Any> classpathMemo(): ConcurrentHashMap<K, V> = ConcurrentHashMap<K, V>().also { onReset(it::clear) }

    /** A memo of facts about a program, by its own trees and descriptors, which it holds weakly. */
    fun <K : Any, V> programMemo(): MutableMap<K, V> =
        Collections.synchronizedMap(WeakHashMap<K, V>()).also { onReset(it::clear) }

    /** Has [reset] run [forget] too, for a memo with a shape of its own. */
    fun onReset(forget: () -> Unit) {
        forgetting += forget
    }

    /**
     * Forgets every program. Only between runs, with no parser in use: pooled ones ([KtoxWarmPool]) close.
     *
     * The compiler's application environment goes as well. The Kotlin Gradle plugin asks for one that is never disposed
     * (`kotlin.environment.keepalive`), and it holds an index of each jar it read, by path alone.
     */
    fun reset() {
        KtoxWarmPool.closeAll()
        forgetting.forEach { it() }
        KotlinCoreEnvironment.disposeApplicationEnvironment()
    }
}
