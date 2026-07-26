@file:KtoxLibrarySource(language = Lua::class)

package fixture.lib

import SameNameNPC
import com.isycat.ktox.annotations.KtoxLibrarySource
import com.isycat.ktox.annotations.NativeName
import com.isycat.ktox.lua.Lua
import kotlin.reflect.KClass

/*
 * #100 fixtures: jar-face extension FUNCTIONS on a NATIVE receiver, compiled with facade
 * @Metadata on the test classpath exactly like a published ktox library. `pokeLib` is a
 * plain native-receiver extension; `removeSelf(KClass)` deliberately SHARES the native
 * member's name (the ktox-dota-lib KClass-overload shape) — its call sites must route to
 * the free face ONLY when a `::class` literal is passed.
 */

fun SameNameNPC.pokeLib() {
    removeSelf()
}

fun SameNameNPC.removeSelf(kind: KClass<*>) {
    println(kind.simpleName)
    removeSelf()
}

fun SameNameNPC.markPocket(kind: KClass<*>) {
    println(kind.simpleName)
}

/** #184 fixture: the object a jar-face extension FUNCTION hands back, with a member to call on it. */
class FxBuff {
    fun trigger() {}
}

/** #184 fixture: the jar-face extension PROPERTY a safe chain starts from (`BaseNPC.valid`). */
val SameNameNPC.fxValid: SameNameNPC?
    get() = this

/** #184 fixture: the jar-face extension FUNCTION the safe chain then calls (`findModifier`). */
fun SameNameNPC.fxFindBuff(kind: String): FxBuff? = if (kind.isEmpty()) null else FxBuff()

/**
 * #185 fixture: the engine MODIFIER base a source modifier extends (dota-lua-types' `ModifierLua`).
 * Its extension members are reached on Kotlin's implicit `this` from inside the subclass body.
 */
@NativeName("FxModifierBase")
interface FxModifierBase {
    @NativeName("GetParentUnit")
    fun parentUnit(): SameNameNPC
}

/** #185 fixture: the extension PROPERTY (ktox-dota-lib's `ModifierLua.serverParent`) read bare. */
val FxModifierBase.fxServerParent: SameNameNPC?
    get() = parentUnit()

/** #185 fixture: the FUNCTION half of the same shape. */
fun FxModifierBase.fxTag(prefix: String): String = prefix
