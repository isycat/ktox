package lua

/**
 * Compiled test dependency class annotated with [ClassOnlyAnnotation].
 * Used to verify that a [com.isycat.ktox.core.KtClassTranspiler] override is resolved via
 * classpath reflection when the annotated element comes from a dependency.
 */
@ClassOnlyAnnotation
class ClassOnlyLibClass {
    val value: Int = 42
    fun describe(): String = "class-only"
}
