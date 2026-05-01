package food

import com.isycat.ktox.annotations.NativeName
import com.isycat.ktox.annotations.TranspileBehavior

/**
 * Compiled test-classpath fixture that carries an explicit
 * `TranspileBehavior.NORMAL` on its class-level @NativeName.
 *
 * Used to verify that the reflection-based native-name reader
 * (`AnnotatedElement.nativeName()`) correctly reads `value` when the
 * compiled annotation also contains a non-default `transpileBehavior`
 * field — i.e. that the "across JARs" path works for both
 * TranspileBehavior.NONE (food.Potato / food.PotatoVendor) and
 * TranspileBehavior.NORMAL (this class).
 */
@NativeName("CookMaster", TranspileBehavior.NORMAL)
class Baker {
    fun bake(): String = "bread"
}
