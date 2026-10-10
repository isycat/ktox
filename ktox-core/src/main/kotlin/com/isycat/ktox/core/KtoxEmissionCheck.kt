package com.isycat.ktox.core

import org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtAnnotated
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtModifierListOwner
import org.jetbrains.kotlin.psi.KtNamedDeclaration
import java.util.ServiceLoader

/** One whole file a transpile emitted, as its target's loader reads it. */
data class KtoxEmittedFile(
    /** The target, as an emission verifier names it: `lua`, `js`, `cpp`. */
    val language: String,
    /** The variant of [language] the file is written in: a lua version (`5.1`, `5.3`), `script` or `module`, a C++ standard. */
    val dialect: String,
    /** The name of the Kotlin file it was emitted from, without its directory. */
    val sourceName: String,
    val text: String,
    /**
     * Whether the program binds declarations its HOST provides ([bindsHostDeclarations]): the file then names what only
     * the host program declares, and a target that checks names (a C++ compiler) can check it only inside that host.
     */
    val bindsHost: Boolean = false,
)

/**
 * A target's own loader, asked whether an emitted file loads: LuaJIT or Lua 5.3 for lua, V8 for JS, the C++ compiler for
 * C++. Each language module's TEST source set provides its verifier through [ServiceLoader], with the engine its tests
 * already run on; a published artifact carries none.
 */
interface KtoxEmissionVerifier {
    /** The [KtoxEmittedFile.language] this verifier loads. */
    val language: String

    /** The loader's first error for [file], or null when it loads. */
    fun problemIn(file: KtoxEmittedFile): String?
}

/** An emitted file its own target cannot load: a ktox bug, whatever a test expected it to contain. */
class KtoxInvalidEmissionException(
    val emitted: KtoxEmittedFile,
    val problem: String,
) : IllegalStateException(
        "ktox emitted ${emitted.language} (${emitted.dialect}) from ${emitted.sourceName} that its target cannot load: " +
            problem + System.lineSeparator() + emitted.text,
    )

/**
 * `-Dktox.verifyEmission=true` hands every file a transpile emits to its target's loader ([KtoxEmissionVerifier]), and a
 * file that does not load fails that transpile with [KtoxInvalidEmissionException]. Every language module's test task sets
 * it, so a test that pins text fails when the text does not load, whatever the pin says: `p:not()` in lua and
 * `constructor(default)` in JS were pinned as expected output while no engine could load them.
 *
 * Every [KtFileTranspiler]'s output passes through here ([KtFileTranspiler.transpileWithMapping]), for every target. With
 * the property set, a target with no verifier on the classpath is an error, never a skipped check.
 */
object KtoxEmissionCheck {
    const val PROPERTY = "ktox.verifyEmission"

    val enabled: Boolean
        get() = System.getProperty(PROPERTY) == "true"

    private val verifiers: Map<String, KtoxEmissionVerifier> by lazy {
        ServiceLoader
            .load(KtoxEmissionVerifier::class.java, KtoxEmissionCheck::class.java.classLoader)
            .associateBy { it.language }
    }

    /** Throws [KtoxInvalidEmissionException] when the check is on and [file]'s target cannot load it. */
    fun verify(file: KtoxEmittedFile) {
        if (!enabled) return
        val verifier =
            verifiers[file.language]
                ?: error("ktox: $PROPERTY is set and no KtoxEmissionVerifier loads ${file.language} (found ${verifiers.keys})")
        verifier.problemIn(file)?.let { throw KtoxInvalidEmissionException(file, it) }
    }
}

/** What a PROGRAM's files bind and declare, for [bindsHostDeclarations]: the same for every file of the program. */
private class ProgramBindings(
    /** The program's files by name: a batch that parsed more files, or others, is another program. */
    val fileNames: Set<String>,
    val bindsInSource: Boolean,
    val packages: Set<String>,
    val declarations: Set<String>,
)

private val PROGRAM_BINDINGS: org.jetbrains.kotlin.com.intellij.openapi.util.Key<ProgramBindings> =
    org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.programBindings")

/**
 * The program-wide half of [bindsHostDeclarations], computed ONCE per program and kept on its first file: it walked
 * every file of the program for every file transpiled - quadratic in the program, and most of a transpile with the
 * check on (35 s of pocket2's 228 files, where the lowering itself is 12 s; a shard's growing parsed set in the suites).
 */
private fun programBindings(allFiles: List<KtFile>): ProgramBindings {
    val holder = allFiles.firstOrNull() ?: return ProgramBindings(emptySet(), false, emptySet(), emptySet())
    val fileNames = allFiles.mapTo(HashSet()) { it.name }
    holder.getUserData(PROGRAM_BINDINGS)?.takeIf { it.fileNames == fileNames }?.let { return it }
    val bindsInSource =
        allFiles.any { program ->
            PsiTreeUtil.collectElementsOfType(program, KtAnnotated::class.java).any { annotated ->
                (annotated as? KtModifierListOwner)?.hasModifier(KtTokens.EXTERNAL_KEYWORD) == true ||
                    annotated.nativeName() != null ||
                    annotated.nativeName("get") != null ||
                    annotated.nativeName("set") != null ||
                    annotated.replaceReferencesWithLiteral() != null
            }
        }
    val packages = allFiles.map { it.packageFqName.asString() }.toSet()
    val declarations =
        allFiles
            .flatMap { program -> PsiTreeUtil.collectElementsOfType(program, KtNamedDeclaration::class.java) }
            .mapNotNull { it.fqName?.asString() }
            .toSet()
    return ProgramBindings(fileNames, bindsInSource, packages, declarations).also { holder.putUserData(PROGRAM_BINDINGS, it) }
}

/**
 * Whether [file], in the program [allFiles], binds declarations its host provides: an `external` declaration, a
 * `@NativeName` binding (the engine's name for a member or a class), a `@ReplaceReferencesWithLiteral` constant (the
 * host's literal), or an import of a declaration that is neither the program's nor the Kotlin or Java libraries'.
 */
fun bindsHostDeclarations(
    file: KtFile,
    allFiles: List<KtFile>,
): Boolean {
    val program = programBindings(allFiles)
    if (program.bindsInSource) return true
    val programPackages = program.packages
    val programDeclarations = program.declarations
    return file.importDirectives.any { import ->
        val fqn = import.importedFqName?.asString() ?: return@any false
        when {
            fqn.startsWith("kotlin.") || fqn.startsWith("java.") -> false
            import.isAllUnder -> fqn !in programPackages
            else -> fqn !in programDeclarations
        }
    }
}
