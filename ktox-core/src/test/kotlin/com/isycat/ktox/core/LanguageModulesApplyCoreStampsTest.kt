package com.isycat.ktox.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * ARCHITECTURE: an expression's value is what core decided it is. Core stamps some decisions on the expression itself
 * (a native call's one value, a `fun interface` conversion, a native handoff), and [KtExpressionTranspiler.asExpression] applies them through
 * [withValueStamps]. A language module that overrides `asExpression` with its own dispatch skips them unless it calls
 * [withValueStamps] too — the JS module's override did, and every converted lambda reached JS as a bare function.
 */
class LanguageModulesApplyCoreStampsTest {
    private val repoRoot: File = File("..").absoluteFile.normalize()

    private val expressionOverride = Regex("""override\s+fun\s+asExpression\(\s*\w+\s*:\s*KtExpression\?""")

    @Test
    fun `every language override of asExpression applies core's expression stamps`() {
        val offenders =
            repoRoot
                .listFiles { f -> f.isDirectory && f.name.startsWith("ktox-") && f.name != "ktox-core" }
                .orEmpty()
                .map { File(it, "src/main/kotlin") }
                .filter { it.isDirectory }
                .flatMap { src -> src.walkTopDown().filter { it.isFile && it.extension == "kt" } }
                .filter { file ->
                    val text = file.readText()
                    expressionOverride.containsMatchIn(text) && !text.contains("withValueStamps(")
                }.map { it.relativeTo(repoRoot).invariantSeparatorsPath }
        assertEquals(emptyList(), offenders)
    }
}
