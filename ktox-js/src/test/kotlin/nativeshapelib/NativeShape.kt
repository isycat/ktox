package nativeshapelib

/**
 * A compiled library that TYPES a foreign object instead of being emitted by ktox — the shape of
 * the panorama layout DSL's `Panel` over the engine's own panel, or a dota extern face. Its
 * archive carries no ktox emission record (no symbol index), because nothing in it was ever
 * transpiled: the object a consumer holds at runtime is the engine's, with plain fields and no
 * table of interfaces.
 *
 * A consumer must therefore read [NativeShape.computed] as a FIELD, whatever its Kotlin
 * declaration looks like here — a getter with a body, which for a class ktox EMITTED would be an
 * accessor call the emitted table answers. The engine's object answers no such call at all.
 */
interface NativeFace

open class NativeShape {
    val computed: String get() = "unset"

    var slot: Int = 0
}
