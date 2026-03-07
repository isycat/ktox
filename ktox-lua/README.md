# ktox-lua

The **Kotlin → Lua** transpiler, built on top of `ktox-core`.

## Responsibility

This module owns exactly one thing: **how to render Kotlin constructs as valid Lua**.

It does **not** decide:
- Which declarations to skip or expand (that is `ktox-core`'s job)
- When to traverse companion objects (core does it)
- Which annotations suppress a declaration (core checks `@ReplaceReferencesWithLiteral`)

It **does** decide:
- `fun` → `function`
- `null` → `nil`
- `?:` → `ktox_elvis(a, b)` (because bare `or` breaks on `false`)
- `class Foo` → a Lua table-based OO pattern
- `for (i in a..b)` → Lua numeric `for` loop
- etc.

## The rule

> **This module ONLY overrides methods to provide target-language text.  
> It NEVER makes Kotlin-semantic decisions.**

If you are about to write logic that asks "is this a companion object?" or "should this declaration be skipped?" — that question belongs in `ktox-core`, not here.

## Runtime library

The transpiler copies a Lua runtime library (`ktox-lib.lua`) alongside the generated code. It provides helpers such as:

- `ktox_elvis(a, b)` — correct `?:` semantics (handles `false` values)
- `ktox_apply(obj, fn)` — Kotlin `apply` scope function
- `ktox_isinstance(obj, cls)` — `is` type check
- `ktox_plus`, `ktox_minus`, `ktox_mapPlus` — collection operators
- `ktox_zip`, `ktox_matches` — other standard-library helpers

Optional stdlib shims (`ktox_math.lua`, `ktox_datetime.lua`, etc.) are only copied when the corresponding Kotlin imports are detected.

## Key classes

| Class | Purpose |
|-------|---------|
| `LuaFileTranspiler` | Top-level file structure, function helpers, type mapping |
| `LuaClassTranspiler` | Class/interface/enum → Lua OO table pattern |
| `LuaFunctionTranspiler` | Named function rendering |
| `LuaPropertyTranspiler` | Property / getter / setter rendering |
| `LuaExpressionTranspiler` | All expressions |
| `LuaBinaryExpressionTranspiler` | Binary operators including elvis, ranges, infix |
| `LuaWhenTranspiler` | `when` → if/elseif chain |
| `LuaObjectTranspiler` | Object declarations / singletons |
