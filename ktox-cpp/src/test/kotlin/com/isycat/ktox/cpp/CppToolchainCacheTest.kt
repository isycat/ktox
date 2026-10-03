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
            val shared = File(scratch, "shared").apply { mkdirs() }
            val toolchain = CppOutputChecker.Toolchain(File(CppExecutionHarness.requiredProperty("ktox.zig.dir")), shared)
            val sources = File(scratch, "src").apply { mkdirs() }

            // A header check compiles one translation unit and links nothing: zig keeps nothing of it.
            val header = File(sources, "Checked.hpp").apply { writeText("#include <string>\ninline int width() { return 3; }\n") }
            assertNull(CppOutputChecker.checkFile(toolchain, header, sources, "c++20"))
            assertEquals(emptyList(), shared.walkTopDown().filter { it.isFile }.toList(), "a header check wrote to the shared cache")

            // A program links libc++, which zig builds into the shared cache once; a second program reuses it as it is.
            fun compile(name: String) {
                val main = File(sources, "$name.cpp").apply { writeText("#include <cstdio>\nint main() { std::puts(\"$name\"); return 0; }\n") }
                val exe = File(sources, if (System.getProperty("os.name").startsWith("Windows")) "$name.exe" else name)
                val (code, log) = toolchain.run(toolchain.compileCommand(main, sources, exe, "c++20"), sources, timeoutSeconds = 900)
                assertEquals(0, code, log)
            }
            compile("first")
            val afterFirst = shared.walkTopDown().filter { it.isFile }.map { it.relativeTo(shared).path }.toSortedSet()
            assertTrue(afterFirst.isNotEmpty(), "zig built nothing into the shared cache for a linked program")
            compile("second")
            val afterSecond = shared.walkTopDown().filter { it.isFile }.map { it.relativeTo(shared).path }.toSortedSet()
            assertEquals(afterFirst, afterSecond, "a second program added to the shared cache")
        } finally {
            scratch.deleteRecursively()
        }
    }
}
