package com.isycat.ktox.core

import org.jetbrains.kotlin.psi.KtFile
import java.io.File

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
    fun of(files: Map<File, KtFile>): String =
        KtoxDeclarationShapes.of(files) { file, ktFile -> "${ktFile.packageFqName.asString()}/${file.name}" }.moduleHash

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
}
