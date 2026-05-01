package js

import com.isycat.ktox.annotations.NativeName
import com.isycat.ktox.annotations.TranspileBehavior

/**
 * Compiled test-classpath fixture with explicit TranspileBehavior.NORMAL on the class-level
 * @NativeName. Used to verify that the reflection-based native-name reader correctly reads
 * `value` from compiled annotations that carry a non-default `transpileBehavior` — proving
 * the "across JARs" path handles TranspileBehavior.NORMAL correctly.
 */
@NativeName("JsBaker", TranspileBehavior.NORMAL)
class Baker {
    @get:NativeName("getBread")
    @set:NativeName("setBread")
    var bread: String = "sourdough"
}
