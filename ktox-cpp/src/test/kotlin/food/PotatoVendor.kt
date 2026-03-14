package food

import com.isycat.ktox.annotations.NativeName

/**
 * Compiled test dependency class used to verify that a class-level @NativeName
 * annotation on a classpath dependency (not a source file) is correctly resolved
 * when the class is used as a type reference (e.g. function parameter).
 */
@NativeName("PoTayToeVendor")
class PotatoVendor {
    fun sell(): String = "potato"
}
