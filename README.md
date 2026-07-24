<div align="center">

![ktox logo](assets/ktox.png)
</div>

# `ktox 0.4.2`

A modular Kotlin source-to-source transpiler framework. Feed it a `.kt` file, get valid
target-language source back — Lua, JavaScript (including Valve Panorama), or C++.

Released on Maven Central under the `com.isycat` group. Full documentation:
**[isycat.github.io/ktox](https://isycat.github.io/ktox/)**.


## The core tenet

> **ktox-core traverses the Kotlin AST and decides *that* something needs to be transpiled.
> Language modules decide *how* to render it.**

This separation is non-negotiable and enforced by an architecture test in every language
module. Before adding logic anywhere, ask:

1. *"Is this a Kotlin-semantic decision?"* → it belongs in **ktox-core**.
2. *"Is this a rendering decision?"* → it belongs in the **language module**.
3. *"Would this code need hacks for C++? Lua? Panorama? Brainfuck?"* → if yes, it is in the wrong place.

`ktox-core` parses the Kotlin, resolves every name once (`@NativeName`, accessors, overloads,
stdlib lowerings) and rewrites the tree; the language modules only render the resolved tree in
their own syntax. No language module performs name resolution or reads annotations.


## Modules

Everything is one Gradle build (no git submodules); each module publishes independently to
Maven Central under `com.isycat`.

| Module | Coordinate | Purpose |
|--------|------------|---------|
| `ktox-annotations` | `com.isycat:ktox-annotations` | Shared annotations for API mapping (`@NativeName`, `@ReplaceReferencesWithLiteral`, …) |
| `ktox-core` | `com.isycat:ktox-core` | PSI bootstrapping (`KotlinParser`), the K1 type oracle, name resolution, the lowering pass, and the **language-agnostic** transpiler interfaces |
| `ktox-lua` | `com.isycat:ktox-lua` | Kotlin → Lua transpiler + Gradle plugin (`com.isycat.ktox.lua`) |
| `ktox-js` | `com.isycat:ktox-js` | Kotlin → JavaScript transpiler + Gradle plugins (`com.isycat.ktox.js` for ESM, `com.isycat.ktox.js.v8` for Valve Panorama) |
| `ktox-cpp` | `com.isycat:ktox-cpp` | Kotlin → C++ transpiler + Gradle plugin (`com.isycat.ktox.cpp`) |
| `ktox-panorama` | `com.isycat:ktox-panorama` | Valve Panorama target: `.dota.xml.kts` layout DSL, `@PanoramaView` panel classes, Sass compilation (a platform, like the languages) |

Downstream, **[ktox-dota](https://github.com/isycat/ktox-dota)** builds a complete Dota 2
addon toolchain on top of this suite.


## Building

```sh
# Build everything
./gradlew build

# Run tests
./gradlew test
```

JDK 21 is required (the build sets a Kotlin toolchain of 21).


## Using ktox

Apply the plugin for your target and point it at your Kotlin sources. For example, Kotlin → Lua:

```kotlin
plugins {
    id("com.isycat.ktox.lua") version "<version>"
}

kotlinToLua {
    outputDirectory.set(layout.buildDirectory.dir("generated/lua"))
}
```

Each language module's `README` and its documentation site cover the target-specific plugin,
type mapping, and `@NativeName` conventions:

- **[ktox-lua](https://isycat.github.io/ktox-lua/)** — Kotlin → Lua (Dota 2 and other Lua environments)
- **[ktox-js](https://isycat.github.io/ktox-js/)** — Kotlin → JavaScript
- **[ktox-cpp](https://isycat.github.io/ktox-cpp/)** — Kotlin → C++


## Adding a new target language

1. Create a new Gradle module (e.g. `ktox-python`).
2. Depend on `ktox-core`.
3. Implement the transpiler interfaces (`KtFileTranspiler`, `KtClassTranspiler`,
   `KtFunctionTranspiler`, `KtPropertyTranspiler`, `KtExpressionTranspiler`, …).
4. Register your transpilers in a `KtFileTranspiler` subclass and wire up a `KotlinParser`
   subclass (see `KotlinToLuaTranspiler` for an example).

**Our ideal:** you should **never** need `ktox-core` changes to add a new language.
