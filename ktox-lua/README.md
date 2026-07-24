# ktox-lua

**Kotlin → Lua transpiler**, built on `ktox-core`.

## Responsibility

This module owns **exactly one thing**: how to render Kotlin constructs as valid Lua.

It does **not** decide which declarations to skip, when to traverse companion objects, or which
annotations suppress a declaration — all of that is `ktox-core`'s job, and requires **zero code**
here. This module only overrides methods to provide target-language text.

## Runtime library

The transpiler ships a `ktox-lib.lua` runtime alongside generated code, providing Lua
implementations of the Kotlin stdlib operations that have no direct Lua equivalent (list/map
helpers, safe-call support, ranges, stable sorts, class/inheritance shims for Lua 5.1 / LuaJIT).

## Using it

```kotlin
plugins {
    id("com.isycat.ktox.lua") version "<version>"
}

kotlinToLua {
    outputDirectory.set(layout.buildDirectory.dir("generated/lua"))
}
```

Depend on `com.isycat:ktox-annotations` (pulled in transitively) to annotate host APIs with
`@NativeName` / `@ReplaceReferencesWithLiteral`. For Dota 2 specifically,
[ktox-dota](https://ktox-dota.isycat.com/) wraps this plugin with the full addon pipeline
(typed engine APIs, `scripts/npc` KeyValues, deploy + `dev` watch).

## Documentation

Full guide, type mapping, and `@NativeName` semantics:
**[isycat.github.io/ktox-lua](https://isycat.github.io/ktox-lua/)**.

### Local preview

Run `python -m mkdocs serve` (or `mkdocs serve`) from this directory.
