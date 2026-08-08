package js

import com.isycat.ktox.annotations.NativeName

/**
 * #230 fixture: the panorama `Panel` DSL shape as a COMPILED dependency — an open class whose
 * `open var` constructor properties are reachable only through the classpath, never the source
 * walk. A bare implicit-`this` WRITE to one of these from a source subclass is the shape under
 * test: `enabled` (plain accessor pair) and `tag` (`@set:NativeName` setter call), each with a
 * same-named DECOY property on an unrelated source class at the use site.
 */
open class ExternWidget(
    open var enabled: Boolean? = null,
    open var visible: Boolean? = null,
    @set:NativeName("SetWidgetTag")
    open var tag: String? = null,
)
