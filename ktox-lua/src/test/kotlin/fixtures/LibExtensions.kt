package fixtures

import com.isycat.ktox.annotations.NativeName

/**
 * Compiled-classpath stand-ins for a published helper library (ktox-dota-lib shapes): an
 * extern-style interface and an EXTENSION PROPERTY on it. Tests resolve these through the
 * test classpath, never as source.
 */
interface FxNPC {
    @get:NativeName("IsAlive")
    val isAlive: Boolean
}

val FxNPC.valid: FxNPC?
    get() = if (isAlive) this else null
