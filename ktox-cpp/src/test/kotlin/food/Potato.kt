package food

import com.isycat.ktox.annotations.NativeName

/**
 * Compiled test dependency interface used to verify that a class-level @NativeName
 * annotation on a classpath dependency (not a source file) is correctly resolved
 * when the interface is used as a type reference (e.g. function parameter).
 */
@NativeName("PoTayToe")
interface Potato {
    fun eat(): String
}
