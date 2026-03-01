package com.isycat.ktox.lua.transpiler

/**
 * Result returned by [FileTranspiler.transpileWithMapping] and
 * [KotlinToLuaTranspiler.transpileWithMapping].
 *
 * @param lua        The generated Lua source text.
 * @param mapping    Dense list of `(luaLine, kotlinLine)` pairs with full
 *                   coverage: every Lua line from 1 to the last line is
 *                   present, obtained by forward-filling the sparse mapping
 *                   from [LuaWriter].
 */
data class TranspileResult(
    val lua: String,
    val mapping: List<Pair<Int, Int>>,
)
