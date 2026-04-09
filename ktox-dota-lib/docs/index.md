# ktox-dota-lib

**ktox-dota-lib** is an opinionated Kotlin library providing enhanced, strongly-typed wrappers and utilities for both Dota 2 VScript (Lua) and Panorama (JS) development.

Unlike `com.isycat.dota:lua-types` and `com.isycat.dota:panorama-types`, which provide direct Kotlin mirrors of the raw Dota 2 API shapes, ktox-dota-lib is intentionally **opinionated** — it offers higher-level abstractions, convenience helpers, and ergonomic patterns that go beyond the raw API surface to make Dota 2 addon development safer and more expressive in Kotlin.

Kotlin sources in this library are annotated with either `@KtoxLibrarySource(language = Lua::class)` or `@KtoxLibrarySource(language = Js::class)` and are automatically transpiled by the `transpileKotlinToLua` / `transpileKotlinToJs` tasks respectively. Consumer projects that declare `ktox-dota-lib` as a dependency automatically receive the transpiled Lua and JS files in their output directory — no manual configuration required.

### Key Features

*   **`onGameEvent` (Lua/VScript):** A strongly-typed wrapper around the Dota 2 VScripts `ListenToGameEvent` API. Kotlin infers the concrete event type from the typed `EventKey` constant, so listener lambdas receive an already-typed event table — no manual casts at the call site.
*   **Panel operators (Panorama/JS):** Syntactic sugar for navigating the Dota 2 Panorama UI panel hierarchy — `["id"]` to find a child panel by ID, and `("selector")` for CSS-like multi-step traversal supporting ID (`#id`), class (`.Class`), type (`TypeName`), and combinator (`>`) selectors.

### Usage

Add the dependency to your addon module:

```kotlin
dependencies {
    implementation("com.isycat:ktox-dota-lib:<version>")
}
```

#### `onGameEvent` (Lua/VScript)

```kotlin
import com.isycat.ktox.dota.lib.onGameEvent
import com.isycat.dota.EventKey.DEMO_STOP
import com.isycat.dota.DemoStop

onGameEvent(DEMO_STOP) { event: DemoStop ->
    println("demo stopped at tick ${event.tick}")
}
```

The corresponding Lua is emitted automatically — no boilerplate required.

#### Panel operators (Panorama/JS)

```kotlin
import com.isycat.ktox.dota.lib.panorama.get
import com.isycat.ktox.dota.lib.panorama.invoke

// Find a child panel by ID
val scoreboard: Panel? = panorama["Scoreboard"]
val players: Panel? = panorama["Scoreboard"]?.get("Players")

// CSS-like selector traversal
val names:  List<Panel> = players(".PlayerName")
val bold:   List<Panel> = players(".PlayerName.BoldLabel")
val byId:   List<Panel> = players("#HeroLabel")
val labels: List<Panel> = players("Label")
val nested: List<Panel> = players(".Row > Label.Active")
val first:  Panel?      = players(".PlayerName").firstOrNull()
```

The corresponding JS is emitted automatically — no boilerplate required.

### Why opinionated?

The shapes and patterns in ktox-dota-lib are deliberately different from the raw Dota 2 Lua/Panorama API. They exist to make common addon tasks feel idiomatic in Kotlin: strong types, inference, and safe wrappers replace the stringly-typed, callback-heavy patterns of the vanilla API.
