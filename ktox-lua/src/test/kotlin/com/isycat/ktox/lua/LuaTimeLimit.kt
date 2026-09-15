package com.isycat.ktox.lua

import org.luaj.vm2.LuaError
import org.luaj.vm2.Varargs
import org.luaj.vm2.lib.DebugLib

/**
 * A time limit on lua running under LuaJ, so a loop that never ends FAILS its test instead of hanging the suite.
 *
 * LuaJ has no interrupt, but its interpreter reports every instruction to the installed debug library, and this one
 * raises a LuaError on the first instruction past the limit. Install it with `globals.load(LuaTimeLimit())`, and call
 * [restart] before each piece of code that gets a limit of its own.
 *
 * The shape it exists for: Lua 5.1 clamps `string.find`'s start position to the string's length, and LuaJ follows it,
 * so a search loop stepping past an empty needle finds it at the end of the string forever.
 */
internal class LuaTimeLimit(
    private val limitMillis: Long = 10_000,
) : DebugLib() {
    @Volatile
    private var startedAt = System.nanoTime()

    fun restart() {
        startedAt = System.nanoTime()
    }

    override fun onInstruction(
        pc: Int,
        v: Varargs,
        top: Int,
    ) {
        if (System.nanoTime() - startedAt > limitMillis * 1_000_000) {
            throw LuaError("still running after $limitMillis ms, which no probe needs: a loop that never ends?")
        }
        super.onInstruction(pc, v, top)
    }
}
