package game

import com.isycat.ktox.annotations.NativeName

/**
 * #230 fixture: a COMPILED open base whose `open var` constructor property is reachable only
 * through the classpath, never the source walk — the lua face of the panorama `Panel` shape.
 * A bare implicit-`this` WRITE to `enabled` from a source subclass, with a same-named DECOY
 * property on an unrelated source class at the use site, is the shape under test.
 *
 * #243 adds the `is`-prefixed pair. Kotlin does NOT capitalise the whole name for those accessors:
 * `val isValid` compiles its getter to `isValid()` (never `getIsValid()`) and `var isTracked`
 * compiles its setter to `setTracked()` (never `setIsTracked()`), which is why probing with the
 * capitalised names alone reported the property ABSENT from the classpath and let a bare
 * implicit-`this` read/write escape as a free name. `title` is the control: an ordinary name whose
 * `@get:NativeName` accessor the capitalised probe finds.
 */
open class CompiledWidget(
    open var enabled: Boolean? = null,
    open var visible: Boolean? = null,
) {
    @get:NativeName("IsValid")
    open val isValid: Boolean get() = false

    @get:NativeName("GetTitle")
    open val title: String get() = ""

    @set:NativeName("SetTracked")
    open var isTracked: Boolean = false
}
