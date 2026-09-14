package js

import com.isycat.ktox.annotations.NativeName

/**
 * An engine handle's interface as a COMPILED dependency: a property bound to an engine accessor pair
 * and a method bound to an engine name. A source interface extends it beside a pure one whose
 * extensions carry the same names (see JsMemberOverExtensionTest).
 */
interface EngineUnit {
    @get:NativeName("GetHealth")
    @set:NativeName("SetHealth")
    var health: Int

    @NativeName("RemoveSelf")
    fun removeSelf()
}
