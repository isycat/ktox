package com.isycat.ktox.lua.transpiler

/**
 * Target Lua language version, which selects how version-specific constructs are emitted.
 *
 * The only current difference is integer bitwise operators: Lua 5.3 has native operators
 * (`&`, `|`, `~`, `<<`, `>>`), whereas Lua 5.1 / LuaJIT (e.g. Dota 2, whose vscripts run on
 * LuaJIT) has none and must use the `bit` library (`bit.band`, `bit.lshift`, …).
 *
 * Defaults to [LUA_5_1] because it is the broadly-portable target (LuaJIT + LuaBitOp), and
 * emitting 5.3 operators into a 5.1 runtime is a load-time syntax error. Opt into [LUA_5_3]
 * only for a true 5.3+ runtime, where native operators are idiomatic and avoid the `bit`
 * dependency.
 */
enum class LuaVersion {
    LUA_5_1,
    LUA_5_3,
}
