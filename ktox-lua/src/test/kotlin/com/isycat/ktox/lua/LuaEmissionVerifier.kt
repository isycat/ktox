package com.isycat.ktox.lua

import com.isycat.ktox.core.KtoxEmissionVerifier
import com.isycat.ktox.core.KtoxEmittedFile
import party.iroiro.luajava.Lua
import party.iroiro.luajava.LuaException
import party.iroiro.luajava.lua53.Lua53
import party.iroiro.luajava.luajit.LuaJit

/**
 * Loads every lua file a test emits in the VM its dialect names: LuaJIT 2.1, the VM Dota runs, for 5.1, and Lua 5.3 for
 * 5.3, both from luajava's natives on Maven Central. A load compiles the chunk and runs nothing. LuaJ, which the executing
 * tests run on, speaks Lua 5.2, and takes a `break` in the middle of a block that LuaJIT refuses.
 */
class LuaEmissionVerifier : KtoxEmissionVerifier {
    override val language: String = "lua"

    override fun problemIn(file: KtoxEmittedFile): String? =
        when (file.dialect) {
            "5.1" -> loadIn(luaJit, file.text)
            "5.3" -> loadIn(lua53, file.text)
            else -> error("ktox: no lua VM for dialect ${file.dialect}")
        }

    private companion object {
        /** One VM per dialect, shared: a load takes milliseconds, and a native state per worker thread would never be freed. */
        val luaJit: Lua by lazy { LuaJit() }
        val lua53: Lua by lazy { Lua53() }

        fun loadIn(
            vm: Lua,
            text: String,
        ): String? =
            synchronized(vm) {
                val top = vm.top
                try {
                    vm.load(text)
                    null
                } catch (e: LuaException) {
                    e.message ?: "does not load"
                } finally {
                    vm.top = top
                }
            }
    }
}
