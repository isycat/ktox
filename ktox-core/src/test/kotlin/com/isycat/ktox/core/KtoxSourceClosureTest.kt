package com.isycat.ktox.core

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

class KtoxSourceClosureTest {
    @Test
    fun `the closure follows explicit, nested, same-package and star-imported names it mentions, transitively`() {
        val root = Files.createTempDirectory("ktox-closure").toFile()
        try {
            fun source(
                path: String,
                text: String,
            ): File = File(root, path).apply { parentFile.mkdirs(); writeText(text) }
            val spec = source("a/Spec.kt", "package a\nimport b.Helper\nimport c.Outer.Inner\nval spec = Helper.value + Inner.x + sibling\n")
            val sibling = source("a/Sibling.kt", "package a\nval sibling = 1\n")
            val bystander = source("a/Bystander.kt", "package a\nval bystander = 1\n")
            val helper = source("b/Helper.kt", "package b\nimport d.*\nobject Helper { val value: Deep = deep() }\n")
            val nested = source("c/Nested.kt", "package c\nobject Outer { object Inner { val x = 1 } }\n")
            val deep = source("d/Deep.kt", "package d\nclass Deep\nfun deep() = Deep()\n")
            val deepTwin = source("d/DeepTwin.kt", "package d\nval twin = 2\n")
            val unrelated = source("e/Unrelated.kt", "package e\nval nope = 0\n")
            val parser = KotlinParser()
            try {
                val files =
                    listOf(spec, sibling, bystander, helper, nested, deep, deepTwin, unrelated).associateWith { parser.parseFile(it) }
                val closure = KtoxSourceClosure.dependencies(files, seeds = listOf(spec))
                // sibling: same package AND mentioned; bystander: same package, never spelled — out.
                // deep: star-imported and mentioned (both as a type and a call); its twin — out.
                assertEquals(setOf(spec, sibling, helper, nested, deep), closure)

                // A script's import lines seed the closure the same way; its identifiers narrow a star import.
                val fromScript =
                    KtoxSourceClosure.dependencies(
                        files,
                        seeds = emptyList(),
                        seedImports = listOf("c.Outer.Inner", "d.*"),
                        seedNames = KtoxSourceClosure.namesOf("val v = Inner.x + twin"),
                    )
                assertEquals(setOf(nested, deepTwin), fromScript)
                // Without names, a star import reaches the whole package.
                val broad = KtoxSourceClosure.dependencies(files, seeds = emptyList(), seedImports = listOf("d.*"))
                assertEquals(setOf(deep, deepTwin), broad)
            } finally {
                parser.close()
            }
        } finally {
            root.deleteRecursively()
        }
    }

    /** A KV spec reading `b.LIMIT` with no import still runs Limits.kt's code: its edits must reach the spec. */
    @Test
    fun `a name spelled with its package reaches its file with no import`() {
        val root = Files.createTempDirectory("ktox-closure-qualified").toFile()
        try {
            fun source(
                path: String,
                text: String,
            ): File = File(root, path).apply { parentFile.mkdirs(); writeText(text) }
            val spec = source("a/Spec.kt", "package a\nval spec: c.Probe = c.Probe(b.LIMIT + b.twice(1))\n")
            val limits = source("b/Limits.kt", "package b\nconst val LIMIT = 1\nfun twice(x: Int) = x * 2\n")
            val probe = source("c/Probe.kt", "package c\nclass Probe(val v: Int)\n")
            val unrelated = source("e/Unrelated.kt", "package e\nval nope = 0\n")
            val parser = KotlinParser()
            try {
                val files = listOf(spec, limits, probe, unrelated).associateWith { parser.parseFile(it) }
                assertEquals(setOf(spec, limits, probe), KtoxSourceClosure.dependencies(files, seeds = listOf(spec)))
            } finally {
                parser.close()
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `import lines and names parse from script text`() {
        assertEquals(
            listOf("a.b.C", "d.*", "e.F"),
            KtoxSourceClosure.importsOf("@file:Suppress(\"x\")\nimport a.b.C\n  import d.*\nimport e.F as G;\nval x = 1\n"),
        )
        assertEquals(setOf("val", "x", "Foo", "bar_1"), KtoxSourceClosure.namesOf("val x = Foo.bar_1(2)"))
        assertEquals(
            listOf("com.acme.hud.Icon", "panel.style"),
            KtoxSourceClosure.qualifiedNamesOf("package p\nimport a.b.C\nval v = com.acme.hud.Icon(panel.style)\n"),
        )
    }
}
