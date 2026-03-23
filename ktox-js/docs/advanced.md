# Advanced Features

## Named Arguments

`ktox-js` automatically reorders named arguments at call sites to match the target function's parameter order. This allows you to use Kotlin's named argument syntax even though JavaScript does not natively support it.

```kotlin
fun foo(a: Int, b: Int, c: Int) {}

fun test() {
    foo(c = 3, a = 1, b = 2)
}
```

Transpiles to:

```javascript
function test() {
    foo(1, 2, 3);
}
```

## Native Interop

### @NativeName

Use `@NativeName` to map a Kotlin declaration to a different name in the generated JavaScript. This is useful for calling existing JavaScript functions or mapping Kotlin names to engine-provided globals.

```kotlin
import com.isycat.ktox.annotations.NativeName

@NativeName("externalFunction")
fun kotlinFunction(x: Int)
```

Calls to `kotlinFunction(42)` will transpile to `externalFunction(42)`.

### @ReplaceReferencesWithLiteral

This annotation suppresses the declaration of a Kotlin property and replaces all references to it with a literal string. This is useful for mapping to global object paths.

```kotlin
import com.isycat.ktox.annotations.ReplaceReferencesWithLiteral

@ReplaceReferencesWithLiteral("GameEvents.Subscribe")
val gameEventsSubscribe: Any = TODO()

fun use() {
    gameEventsSubscribe
}
```

Transpiles to:

```javascript
function use() {
    GameEvents.Subscribe;
}
```

## V8 / Panorama Specifics

When targeting the V8 engine (e.g., in Dota 2 Panorama), `ktox-js` provides specialized behavior:

*   **No Modules:** Emits code suitable for inline script loading by suppressing `import` and `require` statements.
*   **Engine Globals:** Use `@NativeName` and `@ReplaceReferencesWithLiteral` to interact with engine-provided globals without emitting declarations.
*   **Global Access:** Since no modules are used, all top-level declarations are effectively global within the script's scope.

To enable V8 mode, use the `com.isycat.ktox.js.v8` plugin:

```kotlin
plugins {
    id("com.isycat.ktox.js.v8") version "0.1.0"
}

kotlinToV8Js {
    // V8-specific configuration
}
```
