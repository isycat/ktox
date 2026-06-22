import com.isycat.ktox.annotations.NativeName

/**
 * Mirrors the Dota `Vector` type: a method whose `@NativeName` is a Lua metamethod
 * (`__add`).  Used to verify that a call to such a method honours `@NativeName`
 * (emits the renamed `:__add(...)`) rather than the raw Kotlin name (`:add(...)`),
 * including when the receiver is a local whose type is inferred from a property read.
 */
class Vec {
    @NativeName("__add")
    fun add(b: Vec): Vec = this
}

interface HasOrigin {
    @get:NativeName("GetOrigin")
    val origin: Vec
}
