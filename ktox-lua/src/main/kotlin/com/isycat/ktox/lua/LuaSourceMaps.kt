package com.isycat.ktox.lua

import java.io.File

/** The consolidated Lua→Kotlin source map — plain code, shared by the build and the dev runtime. */
object LuaSourceMaps {
    /**
     * Serialise [mappings] to a hand-written YAML file at [dest].
     *
     * Each Lua file section opens with a `source:` key naming the Kotlin
     * source file, followed by range-collapsed line mappings:
     *
     * ```yaml
     * # ktox-lua source mapping
     * features/ControlFlowDemo.lua:
     *   source: features/ControlFlowDemo.kt
     *   1-9: 1
     *   10: 13
     *   11-14: 14
     *   ...
     * ```
     *
     * A single Lua line is emitted as `N: K`; a run of two or more
     * consecutive Lua lines mapping to the same Kotlin line is emitted as
     * `N-M: K`.
     */
    fun writeMappingsYaml(
        dest: File,
        mappings: Map<String, Pair<String, List<Pair<Int, Int>>>>,
    ) {
        val sb = StringBuilder()
        sb.appendLine("# ktox-lua source mapping")
        sb.appendLine("# Maps every generated Lua line to the originating Kotlin source file and line.")
        sb.appendLine("# Format:  <lua_file>:  source: <kotlin_file>  <lua_line_or_range>: <kotlin_line>")
        sb.appendLine()
        for ((luaFile, entry) in mappings.entries.sortedBy { it.key }) {
            val (kotlinFile, lines) = entry
            sb.appendLine("${luaFile.replace('\\', '/')}:")
            sb.appendLine("  source: ${kotlinFile.replace('\\', '/')}")
            var i = 0
            while (i < lines.size) {
                val (startLua, kotlinLine) = lines[i]
                var endLua = startLua
                // Extend the run while the Kotlin line is the same and Lua
                // lines remain consecutive (dense forward-fill guarantees this).
                while (i + 1 < lines.size &&
                    lines[i + 1].second == kotlinLine &&
                    lines[i + 1].first == endLua + 1
                ) {
                    i++
                    endLua = lines[i].first
                }
                if (startLua == endLua) {
                    sb.appendLine("  $startLua: $kotlinLine")
                } else {
                    sb.appendLine("  $startLua-$endLua: $kotlinLine")
                }
                i++
            }
        }
        dest.writeText(sb.toString())
    }
}
