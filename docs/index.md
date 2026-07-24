---
hide:
  - navigation
---

<div style="display:flex; align-items:center;">
  <div style="margin-left:auto; margin-right: auto">
    <img src="assets/ktox.png" width="192" alt="ktox logo">
  </div>
</div>

<h1 style="margin-left: auto; margin-right: auto; width: fit-content">
    <b>ktox</b>: Kotlin → {x} transpilers
</h1>


ktox is a family of Kotlin-to-X transpilers, enabling you to write and share Kotlin code across multiple target languages and platforms. Released on Maven Central under the `com.isycat` group.

**[ktox-lua](https://isycat.github.io/ktox-lua/)**: Kotlin → Lua transpiler. For Dota 2, and other Lua-based environments.

**[ktox-js](https://isycat.github.io/ktox-js/)**: Kotlin → JavaScript transpiler, with a Valve Panorama sub-target.

**[ktox-cpp](https://isycat.github.io/ktox-cpp/)**: Kotlin → C++ transpiler.

**ktox-panorama**: Valve Panorama UI target — a type-safe `.dota.xml.kts` layout DSL, `@PanoramaView` panel classes, and Sass compilation.

Building for Dota 2? **[ktox-dota](https://ktox-dota.isycat.com/)** is a complete addon toolchain built on this suite.

## Architecture principles

- **Core resolves, languages render.** `ktox-core` parses the Kotlin, resolves every name
  (`@NativeName`, accessors, overloads, stdlib lowerings) and rewrites the tree ONCE; the language
  modules (`ktox-lua`, `ktox-js`, `ktox-cpp`) only render the resolved tree in their own syntax. No
  language module performs name resolution or reads annotations — this is enforced by an
  architecture test in each module's suite.
- **The suite is game-agnostic.** Language modules contain nothing specific to any game. Files can be
  excluded from transpilation generically (`excludeFileAnnotations`); game tooling (e.g. Dota KV
  generation) lives in downstream plugins. `ktox-panorama` targets Valve's Panorama UI — a platform,
  like the languages — and is part of the suite.

