<div align="center">

![ktox logo](assets/ktox.png)
</div>

# `ktox 0.3.6`

A modular Kotlin source-to-source transpiler framework. Feed it a `.kt` file, get valid target-language source back.


## The Core Tenet

> **ktox-core traverses the Kotlin AST and decides *that* something needs to be transpiled.  
> Language modules decide *how* to render it.**

This separation is non-negotiable. Before adding logic anywhere, ask yourself:

1. *"Is this a Kotlin-semantic decision?"* → it belongs in **ktox-core**.
2. *"Is this a rendering decision?"* → it belongs in the **language module**.
3. *"Would this code need hacks for C++? Lua? Python? Brainfuck?"* → if yes, it is in the wrong place.

Examples of decisions that belong in **ktox-core**:
- Whether a function annotated `@ReplaceReferencesWithLiteral` should be skipped entirely
- Whether a `companion object` block should be iterated for its members
- Whether an `init {}` block needs to be traversed

Examples of decisions that belong in the **language module**:
- What keyword to use for a function declaration (`function` vs nothing vs `auto`)
- How to represent `null` (`nil` vs `std::nullopt` vs `None`)
- Whether `class` becomes a `struct`, a `class`, a table, etc.


## Modules

| Module | Purpose                                                                                                                                                    |
|--------|------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `ktox-annotations` | Shared Kotlin annotations for API definitions that need/want more complex mapping (`@NativeName`, `@ReplaceReferencesWithLiteral`, …)                      |
| `ktox-core` | PSI bootstrapping (`KotlinParser`), annotation utilities, element extensions, and **language-agnostic** AST traversal, dispatch, and transpiler interfaces |
| `ktox-lua` | Kotlin → Lua transpiler (implements ktox-core interfaces)                                                                                                  |
| `ktox-cpp` | Kotlin → C++ transpiler (implements ktox-core interfaces)                                                                                                  |
| `ktox-js` | Kotlin → JavaScript transpiler (implements ktox-core interfaces; includes V8/Panorama sub-target)                                                          |
| `ktox-lua-docs` | MkDocs documentation site for the Lua transpiler                                                                                                           |
| `ktox-cpp-docs` | MkDocs documentation site for the C++ transpiler                


## Building

```sh
# First time only — initialise submodules
git submodule update --init --recursive

# Build everything
./gradlew build

# Run tests
./gradlew test
```


## Adding a new target language

1. Create a new Gradle module (e.g. `ktox-python`).
2. Depend on `ktox-core`.
3. Implement the transpiler interfaces (e.g., `KtFileTranspiler`, `KtClassTranspiler`, `KtFunctionTranspiler`, `KtPropertyTranspiler`, `KtExpressionTranspiler`).
4. Register your transpilers in a `KtFileTranspiler` subclass and wire up a `KotlinParser` subclass (see `KotlinToLuaTranspiler` for an example).

**Our ideal**: you should **never** need `ktox-core` changes to add a new language.
