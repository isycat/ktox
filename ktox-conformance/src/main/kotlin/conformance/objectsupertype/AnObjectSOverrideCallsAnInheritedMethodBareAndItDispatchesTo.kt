package conformance.objectsupertype.anobjectsoverridecallsaninheritedmethodbareanditdispatchesto

abstract class Effect(val wire: String) {
    protected fun tag(): String = "[$wire]"

    open fun describe(): String = "?"
}

object Reflect : Effect("reflect") {
    // The bare call to the INHERITED tag(): it emitted as a nil global before
    // (pocket2 KTOX-ISSUES #260 — Sandstorm's residual calling chip()).
    override fun describe(): String = tag() + "up"
}

fun probe(): String = Reflect.describe()
