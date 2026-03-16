# ktox-js

**Kotlin → JavaScript transpiler**, built on `ktox-core`.

---

## Responsibility

This module owns **exactly one thing**: how to render Kotlin constructs as valid JavaScript.

It does **NOT** decide:
- Which declarations to skip
- When to traverse companion objects
- Which annotations suppress a declaration

It **DOES** decide:
- `fun` → `function`
- `null` → `null`
- `==` → `===` (structural equality → strict equality)
- `?:` → `??` (nullish coalescing)
- `class Foo(val x: Int)` → `class Foo { constructor(x) { this.x = x; } }`
- `object Registry` → `const Registry = Object.freeze({ ... })`
- `for (i in 1..n)` → `for (let i = 1; i <= n; i++)`
- Extension functions → free functions with receiver as first parameter `self`
- `?.` safe-call → JavaScript optional chaining `?.`

---

## Rule

> This module ONLY overrides methods to provide target-language text.
> It NEVER makes Kotlin-semantic decisions.

All language-agnostic decisions (`@ReplaceReferencesWithLiteral`, `@NativeName` resolution, companion
object expansion, `init {}` block traversal, etc.) are handled entirely by `ktox-core` and require
**zero code** in this module.

---

## Sub-targets

`ktox-js` ships with two Gradle plugins:

| Plugin ID | Class | Module system | Use case |
|-----------|-------|---------------|----------|
| `com.isycat.ktox.js` | `KotlinToJsPlugin` | ESModules | Modern JS / Node.js |
| `com.isycat.ktox.js.v8` | `V8JsPlugin` | None (inline) | Dota 2 Panorama |

Every sub-target is a thin subclass of `JsFileTranspiler` that overrides only what differs.
For example, `V8JsFileTranspiler` simply sets `moduleSystem = JsModuleSystem.None` and extends
the `skipImportPackages` set to include `dota.*` and `panorama.*`.

---

## Runtime library

`ktox-js` does not currently ship a `ktox-lib.js` runtime library (JavaScript's native Array/Map
methods cover most Kotlin stdlib operations directly).  A runtime library will be added in a
future version if needed.

---

## Key classes

| Class | Purpose |
|-------|---------|
| `JsFileTranspiler` | Top-level file structure, import statements, type mapping |
| `JsClassTranspiler` | Class/interface/enum → ES6 class / frozen object |
| `JsFunctionTranspiler` | Named function / method rendering |
| `JsPropertyTranspiler` | Property / getter / setter rendering |
| `JsExpressionTranspiler` | All expressions |
| `JsBinaryExpressionTranspiler` | Binary operators, Elvis (`??`), `in` checks |
| `JsObjectTranspiler` | Object declarations → `Object.freeze({ ... })` |
| `JsWhenTranspiler` | `when` → if/else chain or IIFE |
| `JsWriter` | Indentation-aware string builder (brace-style blocks) |
| `V8JsFileTranspiler` | V8/Panorama sub-target: no module imports, Dota packages skipped |

---

## Type mapping

| Kotlin | JavaScript |
|--------|-----------|
| `Int`, `Long`, `Short`, `Byte` | `number` |
| `Float`, `Double` | `number` |
| `Boolean` | `boolean` |
| `Char`, `String` | `string` |
| `Unit` | `void` |
| `Any` | `any` |
| `T?` | `T \| null \| undefined` |
| `List<T>`, `Array<T>` | `Array` |
| `Map<K,V>` | `Map` |

---

## Adding this to your project

```kotlin
// build.gradle.kts
plugins {
    id("com.isycat.ktox.js") version "x.y.z"
}

kotlinToJs {
    outputDirectory.set(layout.buildDirectory.dir("generated/js"))
}
```

For Dota 2 Panorama:

```kotlin
plugins {
    id("com.isycat.ktox.js.v8") version "x.y.z"
}

kotlinToV8Js {
    outputDirectory.set(layout.buildDirectory.dir("panorama/scripts"))
}
```

---

## V8/Panorama binding pattern

Use `@NativeName` for engine globals and `@ReplaceReferencesWithLiteral` for constant-style access.
Both are handled **automatically by `ktox-core`** — no extra code needed in `ktox-js`.

```kotlin
import com.isycat.ktox.annotations.NativeName
import com.isycat.ktox.annotations.ReplaceReferencesWithLiteral

// $.GetContextPanel() is already available globally in Panorama.
@NativeName("$.GetContextPanel")
external fun getContextPanel(): Panel

// GameEvents.Subscribe is the JS path; no declaration emitted.
@ReplaceReferencesWithLiteral("GameEvents.Subscribe")
val gameEventsSubscribe: (String, (dynamic) -> Unit) -> Int = TODO()
```
