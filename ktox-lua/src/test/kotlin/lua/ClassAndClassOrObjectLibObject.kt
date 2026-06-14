package lua

/**
 * Compiled test dependency object annotated with [ClassAndClassOrObjectAnnotation].
 * Used to verify that the [com.isycat.ktox.core.KtClassOrObjectTranspiler] override (score 2)
 * is used for object elements when no [com.isycat.ktox.core.KtObjectTranspiler] is available,
 * even though a [com.isycat.ktox.core.KtClassTranspiler] is also present (it doesn't apply to
 * objects), resolved via classpath reflection.
 */
@ClassAndClassOrObjectAnnotation
object ClassAndClassOrObjectLibObject {
    val tag = "priority-object"
    fun describe(): String = tag
}
