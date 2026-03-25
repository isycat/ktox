@file:KtoxLibrarySource("lua")

package com.isycat.ktox.dota.lib

import com.isycat.dota.lua.EventKey
import com.isycat.dota.lua.GameEvent
import com.isycat.dota.lua.listenToGameEvent
import com.isycat.ktox.annotations.KtoxLibrarySource

/**
 * Typed wrapper around the Dota 2 VScripts `ListenToGameEvent` API.
 *
 * Registers a strongly-typed listener for a Dota game event.  The [eventName]
 * is one of the typed [EventKey] constants defined in `com.isycat.dota.lua`
 * (e.g. `PLAYER_CHAT`, `DEMO_STOP`).  Kotlin infers the concrete event type
 * [T] from the key, so the [listener] lambda receives an already-typed event
 * table — no manual casts required at the call site.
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
@Suppress("UNCHECKED_CAST")
fun <T : GameEvent> onGameEvent(
    eventName: EventKey<T>,
    context: Any? = null,
    listener: (T) -> Unit,
) {
    listenToGameEvent(eventName as String, listener as (GameEvent) -> Unit, context)
}
