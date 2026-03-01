package com.isycat.ktox.core

/**
 * Result returned by [com.isycat.ktox.lua.transpiler.FileTranspiler.transpileWithMapping] and
 * [com.isycat.ktox.lua.transpiler.KotlinToLuaTranspiler.transpileWithMapping].
 *
 * @param lua        The generated Lua source text.
 * @param mapping    Dense list of `(luaLine, kotlinLine)` pairs with full
 *                   coverage: every Lua line from 1 to the last line is
 *                   present, obtained by forward-filling the sparse mapping
 *                   from [com.isycat.ktox.lua.transpiler.LuaWriter].
 */
data class TranspileResult(
    val lua: String,
    val mapping: List<Pair<Int, Int>>,
)
