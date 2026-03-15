# ktox-js: Kotlin-to-JavaScript Transpiler — Planning Document

## Overview

`ktox-js` is the planned Kotlin-to-JavaScript transpiler module for the ktox framework.
Like `ktox-lua` and `ktox-cpp`, it implements the transpiler interfaces defined in
`ktox-core` and produces target-language output without any language-specific logic
leaking into the shared core.

Our **most critical initial target** is the **V8 JavaScript engine** used by
Dota 2's panorama UI system, but the architecture is designed to accommodate multiple
sub-targets (Node.js, browser, Deno, etc.) with minimal extra code.

---

## Goals

1. **Minimal code per target**: All language-agnostic decisions live in `ktox-core`;
   `ktox-js` only decides *how* to render each element, not *whether* to render it.
2. **Multi-target from day one**: A single `JsFileTranspiler` base class, with
   sub-targets overriding a small number of hooks rather than forking the whole transpiler.
3. **Leverage Kotlin's existing JS stdlib coverage**: Kotlin already compiles to
   JavaScript (Kotlin/JS), which means the mapping from Kotlin constructs to JS idioms
   is well understood and well-tested. We exploit that knowledge (**and whatever code/classes we can realistically**) directly.
4. **Runtime definition skipping**: Full support for `@NativeName` and
   `@ReplaceReferencesWithLiteral` so that Panorama/V8 bindings (like
   `$.GetContextPanel()`) can be referenced from Kotlin without emitting declarations
   that already exist in the engine's global scope.

---

## Architecture

### Module structure

```
ktox-js/
├── src/main/kotlin/com/isycat/ktox/js/
│   ├── KotlinToJsPlugin.kt          # Gradle plugin entry point
│   ├── KotlinToJsTranspiler.kt      # Top-level transpile(file, allFiles) entry
│   ├── transpiler/
│   │   ├── JsFileTranspiler.kt      # Core JS file transpiler (base for all sub-targets)
│   │   ├── JsClassTranspiler.kt     # class → ES6 class (or prototype-based for V8-old)
│   │   ├── JsFunctionTranspiler.kt  # fun → function / arrow function
│   │   ├── JsPropertyTranspiler.kt  # val/var → const/let
│   │   ├── JsExpressionTranspiler.kt
│   │   ├── JsBinaryExpressionTranspiler.kt
│   │   ├── JsObjectTranspiler.kt    # object → frozen singleton literal
│   │   ├── JsWhenTranspiler.kt      # when → switch / if-else chain
│   │   └── JsWriter.kt              # Indentation-aware string builder
│   └── targets/
│       ├── v8/
│       │   ├── V8JsFileTranspiler.kt   # V8/Panorama-specific overrides
│       │   └── V8JsPlugin.kt           # Gradle plugin for V8 target
│       └── node/                       # (future) Node.js-specific overrides
└── src/test/kotlin/com/isycat/ktox/js/
    ├── JsBasicTranspilerTest.kt
    ├── JsNativeNameTest.kt
    ├── JsClassTest.kt
    └── JsV8PanoramaTest.kt            # Panorama-specific binding tests
```

### Core principle (no language-specific logic in ktox-core)

All of the following are **already handled by `ktox-core`** and require **zero code**
in `ktox-js`:

| Concern | Core mechanism |
|---|---|
| Skip `@ReplaceReferencesWithLiteral` declarations | `KtFunctionTranspiler.transpile()`, `KtPropertyTranspiler.transpile()` |
| Resolve `@NativeName` on classes/functions/properties | `KtClassTranspiler.transpile()`, `KtFunctionTranspiler.transpile()`, `KtPropertyTranspiler.transpile()` |
| Companion object member expansion | `KtObjectTranspiler.transpile()` |
| `init {}` block member-property context | `KtDefaultAnonymousInitializerTranspiler` |
| `@ReplaceReferencesWithLiteral` reference inlining map | `KtFileTranspiler.replaceReferencesMap` |
| Transpiler override annotation resolution (`@KtTranspilerOverride`) | `KtFileTranspiler.findClassTranspilerOverride()` |
| Operator overload class collection | `KtFile.collectOperatorOverloadClasses()` |

`JsFileTranspiler` only needs to:
1. Register its language-specific transpilers in `transpilerDefaults`.
2. Implement `createTargetContext()` to wire up a `JsExpressionTranspiler`.
3. Emit import/require lines (or nothing, for inline scripts).

---

## Handling Runtime Definitions (NativeName + ReplaceReferencesWithLiteral)

This is the primary use-case for `@NativeName` and `@ReplaceReferencesWithLiteral` in
the JS context.  Both annotations are **language-agnostic** and already resolved by
`ktox-core`.

### Pattern 1: `@NativeName` for engine globals

Use when the JS runtime already has an object/function under a different name:

```kotlin
// Kotlin (typed interface)
@NativeName("$")
object Panorama {
    @NativeName("$.GetContextPanel")
    external fun getContextPanel(): Panel
}

// Generated JS — declaration is suppressed; references become $.GetContextPanel(...)
```

### Pattern 2: `@ReplaceReferencesWithLiteral` for constants

Use when a Kotlin `val` should become a bare token in JS output (no declaration emitted):

```kotlin
@ReplaceReferencesWithLiteral("GameEvents.Subscribe")
val gameEventsSubscribe: (String, (Any) -> Unit) -> Int = TODO()

// Every reference to gameEventsSubscribe becomes the literal GameEvents.Subscribe
```

### Pattern 3: Skip import/require for engine globals

`JsFileTranspiler` maintains a configurable `skipImportPackages` set (analogous to
`DEFAULT_SKIP_INCLUDE_PACKAGES` in `CppFileTranspiler` and `DEFAULT_SKIP_REQUIRE_PACKAGES`
in `LuaFileTranspiler`).  For V8/Panorama, all `dota.*` and `panorama.*` imports are
skipped — the engine provides those objects globally.

---

## Sub-Target Architecture

Every sub-target is a thin subclass of `JsFileTranspiler` that overrides only what
differs:

```kotlin
// Base: modern ES2015+ output (good for Node/browser/Deno)
open class JsFileTranspiler(file, allFiles, skipImportPackages, ...) : KtFileTranspiler(file, allFiles) {
    open val moduleSystem: JsModuleSystem = JsModuleSystem.ESModules
    // ... standard transpilers registered in transpilerDefaults
}

// V8 (Dota 2 Panorama): older V8 version, specific global bindings
class V8JsFileTranspiler(file, allFiles, ...) : JsFileTranspiler(file, allFiles, V8_SKIP_PACKAGES) {
    override val moduleSystem = JsModuleSystem.None  // No import system in Panorama
    // V8-specific expression transpiler that knows about GameEvents, CustomUIManager, etc.
}
```

### `JsModuleSystem` enum

```kotlin
enum class JsModuleSystem {
    None,         // Inline scripts (Panorama, legacy browsers)
    CommonJS,     // require() / module.exports
    ESModules,    // import / export
    AMD,          // define() / require() (legacy)
}
```

---

## Key Kotlin → JavaScript Mappings

### Types

| Kotlin | JavaScript |
|---|---|
| `Int`, `Long`, `Short`, `Byte` | `number` |
| `Float`, `Double` | `number` |
| `Boolean` | `boolean` |
| `String` | `string` |
| `Unit` | `void` / omit |
| `Any` | `any` (TS) / `Object` |
| `T?` | `T \| null \| undefined` |
| `List<T>`, `Array<T>` | `Array` |
| `Map<K,V>` | `Map` / `Object` |
| `(A, B) -> C` | `(a: A, b: B) => C` |

### Classes

```kotlin
class Counter(var count: Int = 0) {
    fun increment() { count++ }
}
```

```javascript
class Counter {
    constructor(count = 0) {
        this.count = count;
    }
    increment() { this.count++; }
}
```

### Objects (singletons)

```kotlin
object Registry {
    val entries = mutableListOf<String>()
    fun add(s: String) { entries.add(s) }
}
```

```javascript
const Registry = Object.freeze({
    entries: [],
    add(s) { this.entries.push(s); }
});
```

### Extension functions

In JS there is no extension function syntax.  For non-primitive receivers, the same
strategy as C++ applies: emit a free function with the receiver as the first parameter.

```kotlin
fun String.shout(): String = this + "!"
```

```javascript
function shout(self) { return self + "!"; }
```

### Null safety

`?.` chains are emitted using optional chaining (`?.` in modern JS / V8 ES2020+),
or as explicit `!= null &&` guards for older V8 versions:

```kotlin
val name = person?.address?.city
```

```javascript
// Modern JS (ES2020+)
const name = person?.address?.city;

// V8 fallback (configured per sub-target)
const name = person != null && person.address != null ? person.address.city : undefined;
```

### `when` expressions

`when` with a subject → `switch` statement.
`when` without a subject → `if / else if / else` chain.

---

## V8/Panorama-Specific Considerations

### No module system

Panorama JS files are loaded as inline scripts; there is no `require()` or `import`.
`V8JsFileTranspiler` sets `skipImportPackages` to skip everything and emits no import lines.

### Global bindings already provided by the engine

Use `@NativeName` on an `external` object or `@ReplaceReferencesWithLiteral` on a
`val` for each Dota/Panorama global.  The `ktox-core` machinery already handles both.

```kotlin
// dota-panorama-types library (analogous to dota-lua-types for Lua)
@NativeName("GameEvents")
external object GameEventsApi {
    @NativeName("Subscribe")
    fun subscribe(event: String, listener: (dynamic) -> Unit): Int
}
```

### TypeScript output (optional, toggleable via gradle plugin config)

A `V8TypeScriptPlugin` subclass could emit `.ts` files instead of `.js` by:
- Rendering type annotations from Kotlin's PSI type references
- Emitting `interface` instead of `class` for Kotlin interfaces

This would be a separate sub-target registered alongside `V8JsPlugin`.

---

## Implementation Priority

| Priority | Item |
|---|---|
| P0 | `JsFileTranspiler` base + basic function/class/property transpilation |
| P0 | `JsExpressionTranspiler` covering arithmetic, string templates, calls, if/else |
| P0 | `@NativeName` and `@ReplaceReferencesWithLiteral` wired up (free from ktox-core) |
| P0 | `V8JsFileTranspiler` with `moduleSystem = None` and V8-specific skip list |
| P1 | `JsWhenTranspiler` (when → switch/if-else) |
| P1 | Null-safe chain transpilation (`?.` / `?:`) |
| P1 | Collection operations (`listOf`, `mapOf`, etc.) |
| P2 | Extension functions / properties |
| P2 | Operator overloads |
| P2 | Coroutines → `async`/`await` (basic mapping) |
| P3 | TypeScript output sub-target |
| P3 | Node.js sub-target (`CommonJS` module system) |

---

## Testing strategy

Following the same conventions established in `ktox-cpp`:

- Transpiler output assertions use **multi-line strings** (not single-line
  `assertContains(cpp, "foo")`). This is critical for the tests to catch code line ordering, context, etc.
- `@NativeName` tests include at least one **classpath-dependency** test (compiled
  class, not PSI source) to verify reflection-based resolution. The same applies to compiler override annotations (we don't have an example right now, but it must be supported)
- One test file per feature group (`JsClassTest`, `JsNativeNameTest`, etc.).
- A `JsV8PanoramaTest` exercises the full Panorama binding pattern end-to-end.

---

## Open Questions

1. **ES version targeting**: Should V8 sub-target default to ES2015, ES2018, or ES2020?
   Dota 2's V8 version needs investigation; optional chaining (`?.`) requires ES2020+. A: Whatever version Dota 2 uses. We support optional chaining no matter what. If we have to add a helper library, just like c++ and lua, that is 100% fine. We will need one for collections etc.
2. **TypeScript vs plain JS**: Is emitting `.d.ts` type declaration files useful alongside
   `.js` output for IDE tooling? A: Almost certainly
3. **Dota Panorama types library**: Should we ship a `dota-panorama-types` Kotlin library
   (analogous to `dota-lua-types`) in this repo, or keep it in a separate project? A: we are already working on a `dota-panorama-types` library in dota2-kotlin-types that is generated alongside `dota-lua-types`. We must use similar/same patterns, using ktox-annotations for renaming etc. 
4. **`dynamic` type**: Kotlin/JS has a `dynamic` type for escape hatches.  Should
   `ktox-js` support it, and if so, how should it be rendered? A: Maybe in future, don't block it off completely. For now, it's not needed. Kotlin JS will already have an answer for this, I assume.
