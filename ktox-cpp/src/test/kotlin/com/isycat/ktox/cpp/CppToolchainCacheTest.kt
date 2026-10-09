package com.isycat.ktox.cpp

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The compiler's shared cache holds only what zig builds once per target. Every C++ check and compile used to leave a
 * manifest of the file it compiled there as well, at a path no later run asks for again, and the cache under the
 * Gradle user home grew without end (38 GB in two weeks of test runs).
 */
class CppToolchainCacheTest {
    @Test
    fun `a check and a compile leave nothing in the shared cache that a later run could not reuse`() {
        val scratch = Files.createTempDirectory("ktox-zig-cache-test").toFile()
        try {
            // The build's shared cache itself, which holds the per-target builds already: what the test asks is that
            // nothing of a check or a program is ADDED to it. A fresh cache asked the same and had zig build the C runtime
            // and compiler_rt into it first, a minute of the test module for the same proof.
            val shared = File(CppExecutionHarness.requiredProperty("ktox.zig.cache"))
            val toolchain = CppExecutionHarness.toolchain
            val sources = File(scratch, "src").apply { mkdirs() }
            // The cache's entries by name: a manifest in h/, an artifact directory in o/ (what a compile that used this
            // cache as its local one left: 443,000 manifests). A walk into every artifact took 15 s a look.
            fun files(): Set<String> =
                (shared.listFiles() ?: emptyArray())
                    .flatMap { sub -> (sub.list() ?: emptyArray()).map { sub.name + "/" + it } }
                    .toSortedSet()

            // A header check compiles one translation unit and links nothing: zig keeps nothing of it.
            val before = files()
            val header = File(sources, "Checked.hpp").apply { writeText("#include <string>\ninline int width() { return 3; }\n") }
            assertNull(CppOutputChecker.checkFile(toolchain, header, sources, "c++20"))
            assertEquals(before, files(), "a header check wrote to the shared cache")

            // A program links the C runtime and compiler_rt, which zig builds into the shared cache once; a second program
            // reuses them as they are. A C program: linking libc++ for a C++ one built it from source into the fresh
            // cache, three minutes of the test module for the same proof.
            fun compile(name: String) {
                val main = File(sources, "$name.c").apply { writeText("#include <stdio.h>\nint main(void) { puts(\"$name\"); return 0; }\n") }
                val exe = File(sources, if (System.getProperty("os.name").startsWith("Windows")) "$name.exe" else name)
                val command = listOf(toolchain.driver.absolutePath, "cc", "-std=c11", main.absolutePath, "-o", exe.absolutePath)
                val (code, log) = toolchain.run(command, sources, timeoutSeconds = 900)
                assertEquals(0, code, log)
            }
            compile("first")
            val afterFirst = files()
            assertTrue(afterFirst.isNotEmpty(), "the shared cache holds nothing after a linked program")
            compile("second")
            assertEquals(afterFirst, files(), "a second program added to the shared cache")
        } finally {
            scratch.deleteRecursively()
        }
    }
}
