@file:KtoxLibrarySource(language = "lua", source = "classpath:com/isycat/ktox/dota/lib/events.lua")

package com.isycat.ktox.dota.lib

import com.isycat.dota.lua.EventKey
import com.isycat.dota.lua.GameEvent
import com.isycat.ktox.annotations.KtoxLibrarySource
import com.isycat.ktox.annotations.externalSource

/**
 * Typed wrapper around the Dota 2 VScripts `ListenToGameEvent` API.
 *
 * Registers a strongly-typed listener for a game event identified by [eventName].
 * The [listener] receives the event table cast to the concrete [T] type so that
 * field accesses are type-safe at the Kotlin level.
 *
 * In the generated Lua, this resolves to a direct `ListenToGameEvent(...)` call —
 * no additional wrapper overhead is introduced at runtime.
 *
 * This function is a **ktox library source**: instead of being transpiled from
 * Kotlin, the corresponding Lua implementation is bundled in this artifact's JAR
 * (at `com/isycat/ktox/dota/lib/events.lua`) and automatically copied to the
 * consumer project's output directory by the `transpileKotlinToLua` task.
 *
 * Usage:
 * ```kotlin
 * onGameEvent(DEMO_STOP) { event: DemoStop ->
 *     println("demo stopped at tick ${event.tick}")
 * }
 * ```
 */
fun <T : GameEvent> onGameEvent(
    eventName: EventKey<T>,
    context: Any? = null,
    listener: (T) -> Unit,
): Unit = externalSource()
