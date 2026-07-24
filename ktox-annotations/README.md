# ktox-annotations

The shared annotation library for the [ktox](https://isycat.github.io/ktox/) transpiler suite.
These annotations describe how a Kotlin API maps to its target-language form; `ktox-core` reads
them during name resolution, and no language module reads them directly.

| Annotation | Purpose |
|------------|---------|
| `@NativeName("...")` | The name to emit for a declaration or accessor (e.g. a Kotlin `health` property whose getter is the engine's `GetHealth`). |
| `@ReplaceReferencesWithLiteral("...")` | Replace every reference to the declaration with a literal string, emitting no declaration of its own (constant-style host globals). |

## Using it

Published to Maven Central under `com.isycat`:

```kotlin
repositories {
    mavenCentral()
}

dependencies {
    implementation("com.isycat:ktox-annotations:<version>")
}
```

The target-language plugins (`com.isycat.ktox.lua`, `com.isycat.ktox.js`, …) already pull this
in transitively, so a project that only consumes generated output rarely needs it directly — it
is for the API definitions the transpiler reads.
