package game

/**
 * #230 fixture: a COMPILED open base whose `open var` constructor property is reachable only
 * through the classpath, never the source walk — the lua face of the panorama `Panel` shape.
 * A bare implicit-`this` WRITE to `enabled` from a source subclass, with a same-named DECOY
 * property on an unrelated source class at the use site, is the shape under test.
 */
open class CompiledWidget(
    open var enabled: Boolean? = null,
    open var visible: Boolean? = null,
)
