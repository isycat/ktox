import com.isycat.ktox.annotations.NativeName

/**
 * Mirrors the Dota `Vector` type. Arithmetic metamethods are idiomatic Kotlin `operator fun`
 * (as the generator now emits them); non-arithmetic metamethods (`__eq`, `__len`) stay as
 * `@NativeName` methods — and ktox-lua must still render those as their Lua operator.
 */
class Vec {
    operator fun plus(b: Vec): Vec = this

    @NativeName("__eq")
    fun eq(b: Vec): Boolean = false

    @NativeName("__len")
    fun len(): Float = 0f

    @get:NativeName("Length")
    val length: Float get() = 0f
}

interface HasOrigin {
    @get:NativeName("GetOrigin")
    val origin: Vec
}
