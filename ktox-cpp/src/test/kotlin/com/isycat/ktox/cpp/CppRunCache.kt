package com.isycat.ktox.cpp

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/**
 * What compiling, or compiling and running, a piece of C++ answered, kept by everything that decides it: the step and
 * its flags, every text it compiles, ktox-lib.hpp, and the Zig release that compiles it. The same inputs give the same
 * answer, so a test that emits what an earlier run emitted reads that run's answer instead of compiling again. Every C++
 * test compiles what it emits, and nearly all of it is what the run before emitted too: the compiles were most of the
 * suite's hours.
 *
 * The answers live beside Zig's own cache (gradle/ktox-zig.gradle.kts passes `ktox.cpp.results`), shared by every test
 * JVM and worktree. Each is a few kilobytes, written whole or not at all, and the store holds itself to its cap
 * (`ktox.cpp.resultsCapMb`): past it, the oldest answers go when a test JVM first asks. checkKtoxZigCache fails a build
 * that leaves it past the cap all the same.
 */
object CppRunCache {
    private val dir: File? = System.getProperty("ktox.cpp.results")?.let { File(it) }
    private val capBytes: Long = (System.getProperty("ktox.cpp.resultsCapMb")?.toLongOrNull() ?: 256L) shl 20

    /** An answer bigger than this is not kept: compile logs are capped by their callers well below it. */
    private const val MAX_ENTRY_BYTES = 256 * 1024

    /** What decides every answer besides a step's own inputs. */
    private val base: String by lazy {
        val runtime =
            CppRunCache::class.java.getResourceAsStream("/ktox-lib.hpp")?.use { String(it.readBytes(), Charsets.UTF_8) }
                ?: error("ktox-lib.hpp is not on the test classpath")
        digest(listOf("ktox-cpp-run-cache/1", runtime, System.getProperty("ktox.zig.version").orEmpty(), System.getProperty("ktox.zig.sha256").orEmpty()))
    }

    private val pruned: Unit by lazy { prune() }

    /**
     * The answer [compute] gives for [step] over [inputs] - from the store when a run has answered it, else computed and
     * kept. An answer is a list of texts (exit codes, output) in [compute]'s own order.
     */
    fun answer(
        step: String,
        inputs: List<String>,
        compute: () -> List<String>,
    ): List<String> {
        val store = dir ?: return compute()
        pruned
        val file = File(store, digest(listOf(base, step) + inputs))
        read(file)?.let {
            file.setLastModified(System.currentTimeMillis())
            return it
        }
        val answer = compute()
        write(file, answer)
        return answer
    }

    /** At most [limit] characters of [log]: a compile log is kept for its first errors. */
    fun capped(
        log: String,
        limit: Int = 16 * 1024,
    ): String = if (log.length <= limit) log else log.take(limit) + "\n... (${log.length - limit} more characters)"

    private fun digest(parts: List<String>): String {
        val md = MessageDigest.getInstance("SHA-256")
        for (part in parts) {
            val bytes = part.toByteArray(Charsets.UTF_8)
            md.update(bytes.size.toString().toByteArray())
            md.update(0)
            md.update(bytes)
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun read(file: File): List<String>? =
        try {
            DataInputStream(file.inputStream().buffered()).use { input ->
                List(input.readInt()) { String(ByteArray(input.readInt()).also { input.readFully(it) }, Charsets.UTF_8) }
            }
        } catch (_: Exception) {
            null
        }

    private fun write(
        file: File,
        answer: List<String>,
    ) {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            out.writeInt(answer.size)
            for (text in answer) {
                val encoded = text.toByteArray(Charsets.UTF_8)
                out.writeInt(encoded.size)
                out.write(encoded)
            }
        }
        if (bytes.size() > MAX_ENTRY_BYTES) return
        var temp: File? = null
        try {
            file.parentFile.mkdirs()
            temp = File.createTempFile("answer", ".tmp", file.parentFile)
            temp.writeBytes(bytes.toByteArray())
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: Exception) {
            // Another JVM wrote the same answer, or the store is gone: the answer this run computed stands either way.
        } finally {
            temp?.delete()
        }
    }

    /**
     * At most once an hour across every JVM (a stamp in the store): an answer not read for a week goes, as does a write
     * a JVM never finished (an hour-old `.tmp`); past its cap the store drops its least recently read answers until it
     * holds half. Every test JVM used to stat the whole store at its first answer - 96,000 files, 15 s of each JVM.
     */
    private fun prune() {
        val store = dir ?: return
        val now = System.currentTimeMillis()
        val stamp = File(store, ".pruned")
        if (stamp.isFile && stamp.lastModified() > now - 3_600_000) return
        store.mkdirs()
        stamp.writeText(now.toString())
        val hourAgo = now - 3_600_000
        val weekAgo = now - 7L * 24 * 3_600_000
        val files = store.listFiles()?.filter { it.isFile && it !== stamp && it.name != stamp.name } ?: return
        val kept = mutableListOf<File>()
        for (file in files) {
            val stale = if (file.name.endsWith(".tmp")) file.lastModified() < hourAgo else file.lastModified() < weekAgo
            if (stale) file.delete() else kept += file
        }
        var size = kept.sumOf { it.length() }
        if (size <= capBytes) return
        for (file in kept.sortedBy { it.lastModified() }) {
            if (size <= capBytes / 2) break
            val length = file.length()
            if (file.delete()) size -= length
        }
    }
}
