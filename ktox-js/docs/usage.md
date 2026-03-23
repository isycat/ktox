# Installation & Usage

ktox-js provides a Gradle plugin to integrate Kotlin-to-JS transpilation into your build process.

## Gradle Setup

Add the following to your `build.gradle.kts`:

```kotlin
plugins {
    id("com.isycat.ktox-js") version "0.1.0"
}

ktoxJs {
    // Optional: target JS V8, e.g. for Dota 2 Panorama
    useV8 = true 
    
    // Optional: package prefix to strip from output paths
    rootNamespace = "com.example"
}
```

## Command Line Interface

You can also use the `KotlinToJsTranspiler` directly in your own tools:

```kotlin
val transpiler = KotlinToJsTranspiler(useV8 = true)
val js = transpiler.transpile(
    sourceFile = File("src/main/kotlin/MyScript.kt"),
    allSourceFiles = listOf(File("src/main/kotlin/MyScript.kt"))
)
println(js)
```

## Targets

### ES6 Modules (Default)
By default, `ktox-js` generates ES6 modules with `import` and `export` statements. This is suitable for modern web development and Node.js.

### V8 / Panorama (`useV8 = true`)
When targeting Dota 2 Panorama or other embedded V8 environments where scripts are loaded inline:
*   No `import` or `require` statements are emitted.
*   Kotlin `package` declarations are emitted as comments.
*   `dota.` and `panorama.` package imports are automatically ignored at runtime.
