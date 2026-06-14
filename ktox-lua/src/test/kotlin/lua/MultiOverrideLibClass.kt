package lua

/**
 * Compiled test dependency class annotated with [MultiOverrideAnnotation].
 * Used to verify that the [com.isycat.ktox.core.KtClassOrObjectTranspiler] override
 * is selected (score 2) when transpiling a class with a multi-override annotation.
 */
@MultiOverrideAnnotation
class MultiOverrideLibClass(val value: Int)
