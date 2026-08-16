@file:KtoxLibrarySource(language = Lua::class)

package game

import com.isycat.ktox.annotations.KtoxLibrarySource
import com.isycat.ktox.annotations.NativeName
import com.isycat.ktox.annotations.TranspileBehavior
import com.isycat.ktox.lua.Lua

/**
 * Classpath fixture for EXTENSION-RECEIVER member access (pocket2 KTOX-ISSUES #262): an
 * engine-shaped class whose members carry @NativeName, compiled like a typings jar, so an
 * extension on it resolves its bare receiver reads through compiled signatures alone.
 */
class CompiledUnit {
    @get:NativeName("GetEngineName")
    val engineName: String = "compiled"

    @get:NativeName("GetSlotCount")
    val slotCount: Int = 3

    @get:NativeName("GetIndex")
    val index: CompiledEntityIndex = CompiledEntityIndex(7)

    @NativeName("GetItemAt", TranspileBehavior.NORMAL)
    fun itemAt(slot: Int): String? = if (slot == 0) "held" else null
}
