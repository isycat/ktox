package js

import com.isycat.ktox.annotations.NativeName

/**
 * Compiled test dependency class used to verify that @NativeName annotations
 * on classpath dependencies (not source files) are correctly resolved for JS.
 */
class Base {
    @get:NativeName("GetHealth")
    @set:NativeName("SetHealth")
    var health: Int = 100
}
