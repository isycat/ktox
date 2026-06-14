package lua

/**
 * Compiled test dependency object annotated with [MultiOverrideAnnotation].
 * Used to verify that the [com.isycat.ktox.core.KtObjectTranspiler] override
 * wins (score 3) over [com.isycat.ktox.core.KtClassOrObjectTranspiler] (score 2)
 * when transpiling an object with a multi-override annotation.
 */
@MultiOverrideAnnotation
object MultiOverrideLibObject {
    val version = 1
}
