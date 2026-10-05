package com.isycat.ktox.lua

import org.luaj.vm2.Globals

/**
 * What a LuaJ harness answers a program's `require` with: the modules a build deploys beside the program - the runtime's
 * companion libraries (`ktox_math`, `ktox_random`, ...) and the runtime library's modules - loaded the first time one is
 * asked for. Any other name (a module of the program, which the harness loads itself) answers nothing, as the harness's
 * old stub answered every name.
 */
object LuaTestRuntime {
    fun installRequire(globals: Globals) {
        val preload = globals.get("package").get("preload")
        for ((path, text) in KotlinToLuaTranspiler.runtimeLibraryModules) preload.set(path, globals.load(text, "@$path.lua"))
        for (name in listOf("ktox_math", "ktox_random", "ktox_uuid", "ktox_time", "ktox_datetime")) {
            val resource = LuaTestRuntime::class.java.getResource("/$name.lua") ?: continue
            preload.set(name, globals.load(resource.readText(), "@$name.lua"))
        }
        globals
            .load(
                """
                local preload, loaded = package.preload, {}
                require = function(name)
                    if loaded[name] ~= nil then return loaded[name] end
                    local f = preload[name]
                    if f == nil then return nil end
                    loaded[name] = true
                    local value = f(name)
                    if value ~= nil then loaded[name] = value end
                    return loaded[name]
                end
                """.trimIndent(),
                "require.lua",
            ).call()
    }
}
