package lua

/**
 * Compiled test dependency object annotated with [ClassOrObjectAnnotation].
 * Used to verify that the [com.isycat.ktox.core.KtClassOrObjectTranspiler] override
 * is resolved via classpath reflection when the annotated element comes from a dependency.
 */
@ClassOrObjectAnnotation
object ClassOrObjectLibObject {
    val version = 1
}
