package lua

/**
 * Compiled test dependency class annotated with [ClassOrObjectAnnotation].
 * Used to verify that the [com.isycat.ktox.core.KtClassOrObjectTranspiler] override
 * is resolved via classpath reflection when the annotated element comes from a dependency.
 */
@ClassOrObjectAnnotation
class ClassOrObjectLibClass(val value: Int)
