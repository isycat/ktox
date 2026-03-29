package com.isycat.ktox.core

import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Tests for [ktoxLibrarySources] PSI helper in [AnnotationUtil].
 */
class KtoxLibrarySourceAnnotationTest {

    private lateinit var parser: KotlinParser

    @Before
    fun setUp() {
        parser = KotlinParser()
    }

    @After
    fun tearDown() {
        parser.close()
    }

    private fun parse(source: String) = parser.psiFactory.createFile("test.kt", source)

    @Test
    fun `ktoxLibrarySources returns empty list when annotation is absent`() {
        val file = parse("package com.example\nfun foo() {}")
        assertTrue(file.ktoxLibrarySources().isEmpty())
    }

    @Test
    fun `ktoxLibrarySources reads single named annotation`() {
        val file = parse(
            """
            @file:KtoxLibrarySource(language = Lua::class, source = "events.lua")
            package com.example
            """.trimIndent(),
        )
        val sources = file.ktoxLibrarySources()
        assertEquals(1, sources.size)
        assertEquals("lua", sources[0].first)
        assertEquals("events.lua", sources[0].second)
    }

    @Test
    fun `ktoxLibrarySources reads annotation without source defaulting to empty string`() {
        val file = parse(
            """
            @file:KtoxLibrarySource(Lua::class)
            package com.example
            """.trimIndent(),
        )
        val sources = file.ktoxLibrarySources()
        assertEquals(1, sources.size)
        assertEquals("lua", sources[0].first)
        assertEquals("", sources[0].second, "Absent source argument should default to empty string")
    }

    @Test
    fun `ktoxLibrarySources reads multiple annotations`() {
        val file = parse(
            """
            @file:KtoxLibrarySource(language = Lua::class, source = "classpath:com/example/events.lua")
            @file:KtoxLibrarySource(language = Js::class,  source = "https://example.com/events.js")
            package com.example
            """.trimIndent(),
        )
        val sources = file.ktoxLibrarySources()
        assertEquals(2, sources.size)
        assertEquals("lua" to "classpath:com/example/events.lua", sources[0])
        assertEquals("js" to "https://example.com/events.js", sources[1])
    }

    @Test
    fun `ktoxLibrarySources reads positional arguments`() {
        val file = parse(
            """
            @file:KtoxLibrarySource(Lua::class, "events.lua")
            package com.example
            """.trimIndent(),
        )
        val sources = file.ktoxLibrarySources()
        assertEquals(1, sources.size)
        assertEquals("lua", sources[0].first)
        assertEquals("events.lua", sources[0].second)
    }

    @Test
    fun `ktoxLibrarySources handles fully qualified class reference`() {
        val file = parse(
            """
            @file:KtoxLibrarySource(language = com.isycat.ktox.lua.Lua::class, source = "events.lua")
            package com.example
            """.trimIndent(),
        )
        val sources = file.ktoxLibrarySources()
        assertEquals(1, sources.size)
        assertEquals("lua", sources[0].first)
        assertEquals("events.lua", sources[0].second)
    }
}
