package com.isycat.ktox.core

import org.jetbrains.kotlin.psi.KtFile
import java.io.File

/**
 * Which functions of the runtime ([KtoxKotlinRuntime]) each file of a module reached, recorded beside the shapes its
 * next incremental run compares against ([KtoxDeclarationShapes]).
 *
 * Only the frontend can say which: a file spells `orEmpty`, and whether the call is the runtime's depends on what it is
 * called on. Every file of the program is asked, whichever of them a run emits, so an edit to one file had half the
 * program's bodies analyzed. A file the edit does not affect binds its calls as it did when it was last emitted - that is
 * what leaves its output standing - and so its answer stands with it.
 */
object KtoxRuntimeUses {
    /** What a file reached, by the ids [KtoxKotlinRuntime] gives its functions, when its source hashed to [sourceHash]. */
    data class Uses(
        val sourceHash: Long,
        val functions: Set<String>,
    )

    private const val FILE_NAME = "ktox-runtime-uses.txt"
    private const val FORMAT = "ktox-runtime-uses v1"

    fun fileIn(stateDir: File): File = File(stateDir, FILE_NAME)

    fun write(
        stateDir: File,
        uses: Map<String, Uses>,
    ) {
        stateDir.mkdirs()
        fileIn(stateDir).writeText(
            uses.entries.sortedBy { it.key }.joinToString("\n", "$FORMAT\n", "\n$END\n") { (id, of) ->
                "$id\t${of.sourceHash}\t${of.functions.sorted().joinToString(",")}"
            },
        )
    }

    /** What [write] recorded in [stateDir]; nothing where there is no whole record. */
    fun read(stateDir: File): Map<String, Uses> {
        val lines = fileIn(stateDir).takeIf { it.isFile }?.readLines().orEmpty()
        if (lines.firstOrNull() != FORMAT || lines.last() != END) return emptyMap()
        return lines.subList(1, lines.size - 1).filter { it.isNotEmpty() }.associate { line ->
            val (id, hash, functions) = line.split('\t')
            id to Uses(hash.toLong(), functions.split(',').filterTo(LinkedHashSet()) { it.isNotEmpty() })
        }
    }

    /** What each of [files] reached in this run, by the file's id in [ids]; a file nothing has settled has no entry. */
    fun of(
        files: Map<File, KtFile>,
        ids: Map<File, String>,
        sourceHashes: Map<String, Long>,
    ): Map<String, Uses> {
        val uses = LinkedHashMap<String, Uses>()
        for ((file, ktFile) in files) {
            val reached = KtoxKotlinRuntime.reachedIn(ktFile) ?: continue
            uses[ids.getValue(file)] = Uses(sourceHashes[file.absolutePath] ?: continue, reached)
        }
        return uses
    }

    private const val END = "end"
}
