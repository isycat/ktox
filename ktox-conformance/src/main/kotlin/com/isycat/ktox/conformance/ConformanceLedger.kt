package com.isycat.ktox.conformance

import java.io.File

/**
 * What one test JVM of a backend's sharded corpus ran, and which runtime functions the runtime defined and the programs
 * executed: written where the test task asks (`ktox.conformance.ledger`), one file a JVM, rewritten whole after each of
 * its shard classes. The task's checkConformanceLedger reads them all once the test task ends and holds the union to the
 * backend's `<language>-unexecuted.txt` - which no single JVM can, holding only its own shards' programs.
 */
object ConformanceLedger {
    const val PROPERTY = "ktox.conformance.ledger"

    fun record(
        language: String,
        ran: Set<String>,
        defined: Set<String>,
        executed: Set<String>,
    ) {
        val dir = System.getProperty(PROPERTY)?.let { File(it) } ?: return
        dir.mkdirs()
        val text =
            buildString {
                appendLine("corpus ${ConformanceCorpus.programs.size}")
                for (id in ran.sorted()) appendLine("ran $id")
                for (name in defined.sorted()) appendLine("defined $name")
                for (name in executed.sorted()) appendLine("executed $name")
            }
        File(dir, "$language-${ProcessHandle.current().pid()}.txt").writeText(text)
    }
}
