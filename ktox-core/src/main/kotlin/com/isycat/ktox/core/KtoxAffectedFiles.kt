package com.isycat.ktox.core

import org.jetbrains.kotlin.psi.KtFile
import java.io.File

/**
 * Which files' EMISSION a set of declaration changes can reach — the incremental alternative to
 * re-emitting a whole module whenever any shape moves.
 *
 * A file can only depend on a declaration through a name it mentions ([KtoxMentions]: every
 * identifier it spells, plus the operator-convention names its syntax looks up). So:
 *
 * 1. A file mentioning a changed name is affected.
 * 2. An affected file's declarations whose OUTWARD shape mentions a changed name have changed too —
 *    `fun heal() = restore()` when `restore`'s type moved, `val party: List<Pocket>` when `Pocket`
 *    became an interface — so their names join the changed set.
 * 3. Repeat until nothing grows.
 *
 * Rule 2 is what carries TYPE FLOW: a file reading `unit.party.first().hp` mentions `party` and `hp`
 * but never `Pocket`, and still sees Pocket's change, because `party`'s declared type names it.
 *
 * Over-approximating by name (every `size`, not just the changed one) costs extra re-emission, never
 * correctness.
 */
object KtoxAffectedFiles {
    class Result(
        /** Files (sources AND resolution context) whose emission the change can reach. */
        val affected: Set<File>,
        /** The changed names after propagation. */
        val names: Set<String>,
    )

    fun compute(
        changedNames: Set<String>,
        files: Map<File, KtFile>,
        shapes: Map<File, KtoxDeclarationShapes.FileShape>,
    ): Result {
        if (changedNames.isEmpty()) return Result(emptySet(), emptySet())
        val names = HashSet(changedNames)
        val affected = LinkedHashSet<File>()
        val mentions = files.mapValues { (_, ktFile) -> KtoxMentions.of(ktFile) }
        while (true) {
            val newly = files.keys.filter { it !in affected && mentions.getValue(it).any { n -> n in names } }
            if (newly.isEmpty()) break
            affected += newly
            var grew = false
            for (file in affected) {
                val shape = shapes[file] ?: continue
                for (decl in shape.declarations.values) {
                    if (decl.simpleName in names) continue
                    if (decl.signatureNames.any { it in names }) {
                        names += decl.simpleName
                        grew = true
                    }
                }
            }
            if (!grew && newly.isEmpty()) break
        }
        return Result(affected, names)
    }
}
