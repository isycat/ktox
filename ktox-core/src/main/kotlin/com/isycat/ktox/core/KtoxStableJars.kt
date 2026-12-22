package com.isycat.ktox.core

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap

/**
 * Content-stable COPIES of jars, for whatever holds a jar open longer than one task: a pooled or watching parser's
 * classpath ([KtoxWarmPool.stableClasspath]), and the loader a transpile worker keeps between builds
 * ([com.isycat.ktox.core.gradle.KtoxResidentWorkers]). Held open in its place, the original refuses its own project's
 * `clean`, or a publish over it in Maven Local, on Windows.
 *
 * Nothing here names the Kotlin compiler: a Gradle plugin's own class loader, which has none, runs it.
 */
object KtoxStableJars {
    private val copies = ConcurrentHashMap<String, File>()

    /** What tells one state of [entry] from another: its path, size and modification time. */
    fun stamp(entry: File): String = "${entry.absolutePath}:${entry.length()}:${entry.lastModified()}"

    /** The copy of the jar [entry] as it is now, shared by everything that asks. Anything but a jar is itself. */
    fun of(entry: File): File {
        if (!entry.isFile || !entry.name.endsWith(".jar")) return entry
        val key = stamp(entry)
        copies[key]?.takeIf { it.isFile && it.length() == entry.length() }?.let { return it }
        synchronized(copies) {
            copies[key]?.takeIf { it.isFile && it.length() == entry.length() }?.let { return it }
            val dir = File(System.getProperty("java.io.tmpdir"), "ktox-warm-jars").apply { mkdirs() }
            // <source path>-<version>-<name>: a rebuilt jar gets a new copy, and only earlier
            // copies of the SAME source jar are pruned — two projects' `shared.jar` never meet.
            val pathTag = Integer.toHexString(entry.absolutePath.hashCode())
            val versionTag = Integer.toHexString("${entry.length()}:${entry.lastModified()}".hashCode())
            val copy = File(dir, "$pathTag-$versionTag-${entry.name}")
            if (!copy.isFile || copy.length() != entry.length()) {
                // Whole or absent: another JVM reads this directory too, and must never open half a jar.
                val partial = Files.createTempFile(dir.toPath(), "$pathTag-", ".partial")
                try {
                    Files.copy(entry.toPath(), partial, StandardCopyOption.REPLACE_EXISTING)
                    Files.move(partial, copy.toPath(), StandardCopyOption.REPLACE_EXISTING)
                } finally {
                    Files.deleteIfExists(partial)
                }
            }
            // A copy still open elsewhere refuses to delete and simply stays.
            dir.listFiles()?.forEach { old ->
                if (old != copy && old.name.startsWith("$pathTag-") && old.name.endsWith("-${entry.name}")) runCatching { old.delete() }
            }
            copies[key] = copy
            return copy
        }
    }
}
