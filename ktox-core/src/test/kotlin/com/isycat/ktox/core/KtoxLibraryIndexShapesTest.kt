package com.isycat.ktox.core

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The build reads a library's symbol index off its artifact; `dev` layers the library session's live
 * index over that artifact. Declaration shapes record the library index both ways alike, so a dev
 * session started over a library whose sources equal its artifact records the build's shapes — and
 * re-emits nothing.
 */
class KtoxLibraryIndexShapesTest {
    @Test
    fun `an overlay equal to its artifact records the artifact's library index`() {
        val lib = Files.createTempDirectory("ktox-lib-index").toFile()
        try {
            val language = LanguageType("lua")
            File(lib, KtoxLibrarySources.symbolIndexResourcePath(language)).apply {
                parentFile.mkdirs()
                writeText("com.example.shared.Slot=shared/Slot\n")
            }
            val fromArtifact = KtoxLibraryOverlay.symbolIndex(language, listOf(lib), emptyList())
            val overlay = KtoxLibraryOverlay(setOf(lib), File(lib, "out"), mapOf("com.example.shared.Slot" to "shared/Slot"))
            val fromOverlay = KtoxLibraryOverlay.symbolIndex(language, listOf(lib), listOf(overlay))

            assertEquals(mapOf("com.example.shared.Slot" to "shared/Slot"), fromArtifact)
            assertEquals(fromArtifact, fromOverlay)
            val module = KtoxDeclarationShapes.ModuleShapes(emptyMap())
            assertEquals(module.withLibraryIndex(fromArtifact).moduleHash, module.withLibraryIndex(fromOverlay).moduleHash)
        } finally {
            lib.deleteRecursively()
        }
    }
}
