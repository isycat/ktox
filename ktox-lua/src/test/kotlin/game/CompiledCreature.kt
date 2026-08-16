@file:KtoxLibrarySource(language = Lua::class)

package game

import com.isycat.ktox.annotations.KtoxLibrarySource
import com.isycat.ktox.annotations.NativeName
import com.isycat.ktox.annotations.TranspileBehavior
import com.isycat.ktox.lua.Lua

/**
 * Compiled INTERFACE root for the source-subtype leg of #262: pocket2's `PocketUnit` is a SOURCE
 * interface extending the compiled typings, so an extension on it reaches every engine member and
 * every compiled lib extension only through the classpath supertype root — the receiver type
 * itself is never loadable.
 */
interface CompiledCreature {
    @get:NativeName("GetCreatureName")
    val creatureName: String

    @NativeName("GetGearAt", TranspileBehavior.NORMAL)
    fun gearAt(slot: Int): String?
}

/** A compiled lib extension property — known only to the facade, like ktox-dota-lib's `modifiers`. */
val CompiledCreature.tagLine: String
    get() = "tag:" + creatureName
