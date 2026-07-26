import com.isycat.ktox.annotations.NativeName

interface BaseNPC {
    @get:NativeName("GetUnitName")
    val unitName: String

    @get:NativeName("IsAlive")
    val isAlive: Boolean

    @get:NativeName("GetHealth")
    @set:NativeName("SetHealth")
    var health: Int

    @get:NativeName("IsNull")
    val isNull: Boolean

    @NativeName("RemoveSelf")
    fun removeSelf()
}

interface ModifierFixture {
    @get:NativeName("GetParent")
    val parent: BaseNPC
}

/**
 * The modifier shape (#NNN): a classpath base with a CONCRETE `@NativeName` getter property,
 * inherited (never overridden) by a source subclass — mirrors dota-lua-types' `Buff.name`
 * (`@get:NativeName("GetName")`) reached through `ModifierLua`. A bare implicit-`this` read of
 * such an inherited engine accessor must resolve `self:GetName()`, not a nil Lua global.
 */
interface BuffFixture {
    @get:NativeName("GetName")
    val name: String
        get() = ""
}

interface ModifierLuaFixture : BuffFixture

@JvmInline
value class FixtureWireID(val value: Int)

/**
 * pocket2 shared-event shape (#94): the event class is compiled on the transpiler classpath
 * (pocket2's :shared jar) AND present as source. The bare property-level `@NativeName` on a
 * VALUE-CLASS-typed ctor val compiles to a synthetic carrier `getPlayerId-<hash>${'$'}annotations()`
 * whose mangled name collides with the accessor-detection prefix match.
 */
data class FixtureWireEvent(
    val index: Int,
    @NativeName("PlayerID")
    val playerId: FixtureWireID = FixtureWireID(-1),
)

/** #95 fixture: a native whose @NativeName EQUALS its source name (the CBaseEntity shape). */
@NativeName("SameNameNPC")
interface SameNameNPC {
    @NativeName("RemoveSelf")
    fun removeSelf()

    /** #100 fixture: STRING member colliding with a jar KClass-overload extension. */
    @NativeName("MarkPocket")
    fun markPocket(name: String)
}

/** #126 fixture: an extern MIDDLE type between SameNameNPC and source subtypes. */
@NativeName("SameNameNPCPlus")
interface SameNameNPCPlus : SameNameNPC

@NativeName("CFixtureNPC")
interface RenamedNPC {
    @get:NativeName("GetUnitName")
    val unitName: String

    @NativeName("RemoveSelf")
    fun removeSelf()
}

/**
 * #174 fixture: the engine-modifier shape — a classpath interface whose hooks carry
 * `@NativeName`, reached by source subclasses through their own bases. A project interface that
 * happens to declare a member of the SAME NAME (see the matrix test) must not have its override
 * renamed to the engine hook.
 */
interface EngineHookFixture {
    @NativeName("OnKill")
    fun onKill(event: Any) {}

    @NativeName("OnCreated")
    fun onCreated() {}
}
