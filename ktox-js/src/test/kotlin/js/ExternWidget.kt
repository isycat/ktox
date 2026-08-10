package js

import com.isycat.ktox.annotations.NativeName

/**
 * #230 fixture: the panorama `Panel` DSL shape as a COMPILED dependency — an open class whose
 * `open var` constructor properties are reachable only through the classpath, never the source
 * walk. A bare implicit-`this` WRITE to one of these from a source subclass is the shape under
 * test: `enabled` (plain accessor pair) and `tag` (`@set:NativeName` setter call), each with a
 * same-named DECOY property on an unrelated source class at the use site.
 *
 * #243 adds the `is`-prefixed pair. Kotlin does NOT capitalise the whole name for those accessors:
 * `val isValid` compiles its getter to `isValid()` (never `getIsValid()`) and `var isTracked`
 * compiles its setter to `setTracked()` (never `setIsTracked()`), which is why probing with the
 * capitalised names alone reported the property ABSENT from the classpath and let a bare
 * implicit-`this` read/write escape as a free name. `title` is the control: an ordinary name whose
 * `@get:NativeName` accessor the capitalised probe finds.
 */
open class ExternWidget(
    open var enabled: Boolean? = null,
    open var visible: Boolean? = null,
    @set:NativeName("SetWidgetTag")
    open var tag: String? = null,
) {
    @get:NativeName("IsValid")
    open val isValid: Boolean get() = false

    @get:NativeName("GetTitle")
    open val title: String get() = ""

    @set:NativeName("SetTracked")
    open var isTracked: Boolean = false
}
