@file:KtoxLibrarySource("lua")

package com.isycat.ktox.dota.lib

import com.isycat.dota.lua.EventKey
import com.isycat.dota.lua.GameEvent
import com.isycat.dota.lua.listenToGameEvent
import com.isycat.ktox.annotations.KtoxLibrarySource

/**
 * Typed wrapper around the Dota 2 VScripts `ListenToGameEvent` API.
 *
 * Registers a strongly-typed listener for a game event identified by [eventName].
 * The [listener] receives the event table cast to the concrete [T] type so that
 * field accesses are type-safe at the Kotlin level.
 *
 * This function is annotated with `@KtoxLibrarySource("lua")` (auto-transpile
 * mode): the `transpileKotlinToLua` task transpiles this file to Lua and
 * bundles the output inside the published JAR.  Consumer projects that declare
 * `ktox-dota-lib` as a dependency automatically receive `events.lua` in their
 * output directory — no manual configuration required.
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
) {
    listenToGameEvent(eventName as Any as String, { e -> listener(e as T) }, context)
}
