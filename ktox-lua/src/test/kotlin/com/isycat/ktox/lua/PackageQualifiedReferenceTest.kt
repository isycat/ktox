package com.isycat.ktox.lua

import com.isycat.ktox.core.KtoxUnsupportedException
import org.junit.After
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * A reference spelled with its package (`com.acme.shared.LIMIT`) is legal Kotlin with no import at
 * all. It reached the output as written — `com` is a nil global in Lua — and, with no import
 * directive to key off, nothing required the declaring module either. It must emit exactly what the
 * imported spelling emits.
 */
class PackageQualifiedReferenceTest {
    private val dirs = mutableListOf<File>()

    @After
    fun tearDown() {
        dirs.forEach { it.deleteRecursively() }
    }

    private val shared =
        """
        package com.acme.shared

        const val LIMIT = 3

        fun twice(x: Int): Int = x * 2

        class Probe(val id: Int)
        """

    /** The user file's emission, transpiled beside [shared] by a transpiler of its own. */
    private fun emit(user: String): String {
        val dir = Files.createTempDirectory("ktox-lua-package-qualified").toFile().also { dirs += it }
        val files =
            listOf(
                File(dir, "Shared.kt").apply { writeText(shared.trimIndent()) },
                File(dir, "User.kt").apply { writeText(user.trimIndent()) },
            )
        val transpiler = KotlinToLuaTranspiler()
        try {
            return transpiler.transpile(files.last(), allSourceFiles = files)
        } finally {
            transpiler.close()
        }
    }

    @Test
    fun `a package-qualified constant, function and class emit what their imports would`() {
        // Blank lines stand in for the imports, so both spellings keep the same line numbers.
        val imported =
            emit(
                """
                package com.acme.game

                import com.acme.shared.LIMIT
                import com.acme.shared.Probe
                import com.acme.shared.twice

                fun label(): String = "limit ${'$'}{LIMIT}"

                fun doubled(): Int = twice(LIMIT)

                fun probe(): Int = Probe(1).id
                """,
            )
        val qualified =
            emit(
                """
                package com.acme.game





                fun label(): String = "limit ${'$'}{com.acme.shared.LIMIT}"

                fun doubled(): Int = com.acme.shared.twice(com.acme.shared.LIMIT)

                fun probe(): Int = com.acme.shared.Probe(1).id
                """,
            )
        assertEquals(imported, qualified)
    }

    /** `LIMIT` bare would read the parameter: neither target can spell the constant beside it. */
    @Test
    fun `a package-qualified reference whose bare name reaches something else is rejected loudly`() {
        val ex =
            assertFailsWith<KtoxUnsupportedException> {
                emit(
                    """
                    package com.acme.game

                    fun limitOf(LIMIT: Int): Int = LIMIT + com.acme.shared.LIMIT
                    """,
                )
            }
        assertContains(ex.message ?: "", "com.acme.shared.LIMIT")
    }
}
