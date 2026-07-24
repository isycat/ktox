@file:KtoxLibrarySource(language = Lua::class)

package fixture.lib

import SameNameNPC
import com.isycat.ktox.annotations.KtoxLibrarySource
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
