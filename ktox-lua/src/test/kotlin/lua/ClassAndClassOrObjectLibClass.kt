package lua

/**
 * Compiled test dependency class annotated with [ClassAndClassOrObjectAnnotation].
 * Used to verify that the [com.isycat.ktox.core.KtClassTranspiler] override (score 3) outranks
 * the [com.isycat.ktox.core.KtClassOrObjectTranspiler] override (score 2) for class elements,
 * resolved via classpath reflection.
 */
@ClassAndClassOrObjectAnnotation
class ClassAndClassOrObjectLibClass {
    val value: Int = 0
    fun describe(): String = "priority-class"
}
