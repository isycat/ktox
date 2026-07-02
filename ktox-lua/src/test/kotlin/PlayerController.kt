import com.isycat.ktox.annotations.NativeName

interface PlayerController {
    @get:NativeName("IsPlayer")
    val isPlayer: Boolean

    @get:NativeName("IsAlive")
    val isAlive: Boolean

    @get:NativeName("GetAssignedHero")
    val assignedHero: BaseNPC

    @get:NativeName("GetTeam")
    val team: Int

    // Getter returns a value class → its JVM method name is mangled (getPlayerID-<hash>); the @NativeName
    // resolution must still find it.
    @get:NativeName("GetPlayerID")
    val playerID: PlayerID

    // BARE @NativeName on a var = a plain property rename (carried on the synthetic `…$annotations`), NOT a
    // getter/setter method. `obj.label = v` must be a FIELD assignment, not a setter call.
    @NativeName("label")
    var label: String

    // @set:NativeName = a real setter method → `obj.tag = v` IS a call (obj:SetTag(v)).
    @get:NativeName("GetTag")
    @set:NativeName("SetTag")
    var tag: String

    // Two overloads of the same name with different @NativeNames — the transpiler must resolve a call to
    // the overload whose parameter type matches the ARGUMENT type (signature-based overload resolution).
    @NativeName("AddByName")
    fun addThing(name: String)

    @NativeName("AddByController")
    fun addThing(other: PlayerController)

    // A String member binding; a source/lib EXTENSION `ping(PlayerController)` overloads it by arg type.
    @NativeName("PingName")
    fun ping(name: String)
}

// A top-level (receiver-less) function whose RETURN TYPE carries @NativeName members. The transpiler
// must resolve the return type of a bare call so members resolve on the result — both
// `spawnController().tag = …` and `val c = spawnController(); c.tag = …` — instead of degrading to a
// bare (no-op) field access. Mirrors dota's `external fun spawnDOTAShopTriggerRadiusApproximate(): …`.
@NativeName("SpawnController")
external fun spawnController(): PlayerController
