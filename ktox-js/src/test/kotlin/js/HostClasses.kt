package js

import com.isycat.ktox.annotations.NativeName

/**
 * Classes the target runtime defines, as a COMPILED dependency declares them - the way dota-lua-types declares the
 * engine's (`@NativeName("CDOTA_BaseNPC") interface BaseNPC : CBaseAnimatingOverlay`): the class-level name is the one
 * the runtime binds the class to, and ktox emits no definition for it (see JsNativeClassCheckTest).
 */
@NativeName("CHost_Entity")
interface HostEntity {
    @NativeName("GetName")
    fun name(): String
}

@NativeName("CHost_Unit")
interface HostUnit : HostEntity

/**
 * An event's payload, the way dota-lua-types declares one: a data class, whose values are plain records ktox builds as
 * literals, and whose class-level name is the event's - no class of the runtime's.
 */
@NativeName("host_spawned")
data class HostSpawned(
    val id: Int,
)
