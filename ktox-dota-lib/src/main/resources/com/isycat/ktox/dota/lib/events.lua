-- package: com.isycat.ktox.dota.lib
-- ktox-dota-lib: events.lua
-- Typed wrapper around the Dota 2 VScripts ListenToGameEvent API.
-- This file is bundled in the ktox-dota-lib JAR and automatically copied to the
-- consumer project output directory by the transpileKotlinToLua task.

require("ktox-lib")

---Registers a typed listener for a Dota 2 game event.
---
---This is the Lua equivalent of the Kotlin `onGameEvent` function.
---The `listener` receives the raw event table. Use the `eventName` string key
---(typically obtained from an `EventKey` constant) to subscribe.
---
---@generic T: GameEvent
---@param eventName EventKey
---@param context any
---@param listener fun(event: T): void
function onGameEvent(eventName, context, listener)
    ListenToGameEvent(eventName, function(e)
        listener(e)
    end, context)
end
