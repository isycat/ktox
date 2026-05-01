package game

import com.isycat.ktox.annotations.NativeName
import com.isycat.ktox.annotations.TranspileBehavior
import com.isycat.ktox.annotations.externalSource

/**
 * Compiled test-classpath fixture: top-level function with explicit
 * TranspileBehavior.NORMAL on its @NativeName annotation.
 *
 * Verifies that the reflection-based call-site resolver reads `value`
 * correctly from compiled annotations that carry a non-default
 * `transpileBehavior` field (i.e. "across JARs" works for NORMAL).
 */
@NativeName("NormalNativeFn", TranspileBehavior.NORMAL)
fun normalNativeFn(x: Int): Int = externalSource()
