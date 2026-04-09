# ktox-dota-lib

**ktox-dota-lib** is an opinionated Kotlin library providing enhanced, strongly-typed wrappers and utilities for Dota 2 VScript (Lua) development.

Unlike `com.isycat.dota:lua-types`, which provides direct Kotlin mirrors of the Dota 2 Panorama/Lua API shapes, ktox-dota-lib is intentionally **opinionated** — it offers higher-level abstractions, convenience helpers, and ergonomic patterns that go beyond the raw Dota 2 API surface to make VScript development safer and more expressive in Kotlin.

The Kotlin sources in this library are annotated with `@KtoxLibrarySource(language = Lua::class)` and are automatically transpiled to Lua by the `transpileKotlinToLua` task. Consumer projects that declare `ktox-dota-lib` as a dependency automatically receive the transpiled Lua files in their output directory — no manual configuration required.

### Key Features

*   **`onGameEvent`:** A strongly-typed wrapper around the Dota 2 VScripts `ListenToGameEvent` API. Kotlin infers the concrete event type from the typed `EventKey` constant, so listener lambdas receive an already-typed event table — no manual casts at the call site.

### Usage

Add the dependency to your addon module:

```kotlin
dependencies {
    implementation("com.isycat:ktox-dota-lib:<version>")
}
```

#### `onGameEvent`

```kotlin
import com.isycat.ktox.dota.lib.onGameEvent
import com.isycat.dota.EventKey.DEMO_STOP
import com.isycat.dota.DemoStop

onGameEvent(DEMO_STOP) { event: DemoStop ->
    println("demo stopped at tick ${event.tick}")
}
```

The corresponding Lua is emitted automatically — no boilerplate required.

### Why opinionated?

The shapes and patterns in ktox-dota-lib are deliberately different from the raw Dota 2 Lua/Panorama API.  They exist to make common VScript tasks feel idiomatic in Kotlin: strong types, inference, and safe wrappers replace the stringly-typed, callback-heavy patterns of the vanilla API.
