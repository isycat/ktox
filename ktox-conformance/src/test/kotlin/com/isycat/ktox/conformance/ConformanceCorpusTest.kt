package com.isycat.ktox.conformance

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Every corpus program is well formed: its package is its own and matches its path, and the JVM answers it. */
class ConformanceCorpusTest {
    @Test
    fun `every program sits in a package named for its path`() {
        val wrong =
            ConformanceCorpus.programs.filter {
                it.packageName != "conformance." + it.id.replace('/', '.').lowercase()
            }
        assertTrue(wrong.isEmpty(), "each program's package is `conformance.<dir>.<file name, lowercased>`:\n" + wrong.joinToString("\n") { "  ${it.id}: ${it.packageName}" })
    }

    @Test
    fun `no two programs share a package`() {
        val shared = ConformanceCorpus.programs.groupBy { it.packageName }.filterValues { it.size > 1 }
        assertEquals(emptyMap(), shared.mapValues { (_, v) -> v.map { it.id } })
    }

    @Test
    fun `no answer carries what only this JVM run decides`() {
        // A class's default toString ends in its identity hash, a different number every run: a backend compared against
        // it fails at random. A program prints the part Kotlin decides (the name before the `@`).
        val identity = Regex("""[A-Za-z_$][A-Za-z0-9_$.]*@[0-9a-f]{5,8}\b""")
        val unstable =
            ConformanceCorpus.programs.mapNotNull { program ->
                runCatching { program.jvmAnswer }.getOrNull()?.let { answer -> identity.find(answer)?.let { "  ${program.id}: ${it.value}" } }
            }
        assertTrue(unstable.isEmpty(), "answers carrying an identity hash:\n" + unstable.joinToString("\n"))
    }

    @Test
    fun `the JVM answers every program`() {
        val failures =
            ConformanceCorpus.programs.mapNotNull { program ->
                runCatching { program.jvmAnswer }.exceptionOrNull()?.let { "  ${program.id}: ${it.cause ?: it}" }
            }
        assertTrue(failures.isEmpty(), "a corpus program must answer on the JVM (catch what it expects to be thrown):\n" + failures.joinToString("\n"))
    }
}
