package com.isycat.ktox.core

import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtDeclaration
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtTypeAlias
import java.io.File
import java.security.MessageDigest

/**
 * A hash of every DECLARATION SHAPE in a module — the thing an incremental run has to watch
 * besides the files that changed.
 *
 * A transpiled file is not a function of its own source. What a call site emits depends on
 * declarations it can SEE: whether a property has an accessor (a field read or a getter call),
 * what a receiver's type is, what a name resolves to, whether a member somewhere shadows a
 * stdlib name. So changing one file can change the correct output of files nobody touched — and
 * an incremental run that re-emits only the changed file leaves the rest behind, still calling
 * an API that no longer exists.
 *
 * That failure is SILENT, which is what makes it worth a whole pass: the build is green, the
 * changed file is right, and the stale ones read a field that is now nil. It cost a live game a
 * turn engine — `val actives` gained a getter, and every sweep in every other file went on
 * emitting `events.actives` against a class that no longer had the field.
 *
 * So: hash the shapes, and when they move, re-emit everything. Editing a function BODY — the
 * common case, and the one the incremental path exists for — leaves this untouched.
 *
 * Deliberately over-inclusive. Private members count, because they can capture a stdlib lowering
 * module-wide; bodies do not, because nothing outside a file can read one.
 */
object KtoxApiSignature {
    private const val FILE_NAME = "ktox-api-shapes.txt"

    /** Where [read]/[write] keep the last run's signature — task scratch, never swept output. */
    fun fileIn(scratchDir: File): File = File(scratchDir, FILE_NAME)

    /**
     * The signature of [files], stable across runs and independent of map iteration order.
     *
     * A file is identified by its PACKAGE and name, never by its absolute path: an absolute one
     * moves with the checkout and the build directory, and would force a full re-emission on
     * every machine that is not the one that last built.
     */
    fun of(files: Map<File, KtFile>): String {
        val digest = MessageDigest.getInstance("SHA-256")
        files.entries
            .map { (file, ktFile) -> "${ktFile.packageFqName.asString()}/${file.name}" to ktFile }
            .sortedBy { it.first }
            .forEach { (id, ktFile) ->
                digest.update(id.toByteArray())
                digest.update(shapeOf(ktFile).toByteArray())
            }
        return digest.digest().joinToString("") { byte -> "%02x".format(byte) }
    }

    /** True when [signature] differs from what [scratchDir] last recorded (or nothing has). */
    fun changedSince(
        scratchDir: File,
        signature: String,
    ): Boolean {
        val stored = fileIn(scratchDir)
        return !stored.isFile || stored.readText() != signature
    }

    /** Records [signature] as the shape of the tree that was just emitted in full. */
    fun write(
        scratchDir: File,
        signature: String,
    ) {
        scratchDir.mkdirs()
        fileIn(scratchDir).writeText(signature)
    }

    private fun shapeOf(ktFile: KtFile): String =
        buildString {
            append(ktFile.packageFqName.asString()).append('\n')
            // Imports steer resolution, so a changed import list is a changed shape.
            ktFile.importDirectives.map { it.text }.sorted().forEach { append(it).append('\n') }
            ktFile.declarations.forEach { appendDeclaration(it) }
        }

    private fun StringBuilder.appendDeclaration(declaration: KtDeclaration) {
        append(declaration.javaClass.simpleName).append('|')
        append(declaration.modifierList?.text ?: "").append('|')
        append(declaration.name ?: "").append('|')
        when (declaration) {
            is KtNamedFunction -> {
                append(declaration.receiverTypeReference?.text ?: "").append('|')
                append(declaration.valueParameters.joinToString(",") { parameterShape(it) }).append('|')
                append(declaration.typeReference?.text ?: "").append('|')
                // An expression body IS the declared type when none is written, so its presence
                // (not its content) belongs to the shape.
                append(if (declaration.hasBlockBody()) "block" else "expr")
            }

            is KtProperty -> {
                append(declaration.receiverTypeReference?.text ?: "").append('|')
                append(declaration.typeReference?.text ?: "").append('|')
                append(if (declaration.isVar) "var" else "val").append('|')
                append(if (declaration.hasDelegate()) "delegated" else "plain").append('|')
                // THE case that started this: a custom accessor turns a field read into a call.
                append(declaration.accessors.joinToString(",") { accessor ->
                    (if (accessor.isGetter) "get" else "set") + (if (accessor.hasBody()) "+body" else "")
                })
            }

            is KtClassOrObject -> {
                append(declaration.superTypeListEntries.joinToString(",") { it.text }).append('|')
                append(
                    declaration.primaryConstructor
                        ?.valueParameters
                        ?.joinToString(",") { parameterShape(it) } ?: "",
                )
                declaration.declarations.forEach { member ->
                    append('\n').append("  ")
                    appendDeclaration(member)
                }
            }

            is KtTypeAlias -> append(declaration.getTypeReference()?.text ?: "")

            else -> append(declaration.text.substringBefore('{').trim())
        }
        append('\n')
    }

    private fun parameterShape(parameter: KtParameter): String =
        (parameter.modifierList?.text ?: "") + " " +
            parameter.name + ":" + (parameter.typeReference?.text ?: "") +
            (if (parameter.hasDefaultValue()) "=" else "")
}
