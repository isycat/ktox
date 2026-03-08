# ktox-cpp

<p align="center">
  <img src="assets/ktox.png" alt="ktox logo" width="256">
</p>

**ktox-cpp** is the Kotlin-to-C++ transpiler module of the [KotlinToLua](https://github.com/isycat/KotlinToLua) project.  It converts Kotlin source files into idiomatic C++ header files (`#pragma once` / `.hpp`), leveraging modern C++ features such as `std::optional`, `std::vector`, `std::unordered_map`, structured bindings, and lambda expressions.

---

## Quick Start

Apply the plugin in your Kotlin project's `build.gradle.kts`:

```kotlin
plugins {
    id("com.isycat.ktox.cpp")
}
```

By default the plugin transpiles every `.kt` file in `src/main/kotlin` and writes the corresponding `.hpp` file under `build/ktox-cpp/`.  Include `ktox-lib.hpp` in your C++ project to pull in the runtime support header.

---

## Architecture overview

| Kotlin concept | C++ output |
|---|---|
| `package com.example` | `namespace com { namespace example { … } }` |
| `class Foo(val x: Int)` | `class Foo { public: int32_t x; … };` |
| `interface Bar` | `class Bar { public: virtual … = 0; };` |
| `enum class Direction` | `enum class Direction { … };` |
| `object Config` | `struct Config` with `static Config& instance()` |
| `fun foo(a: Int): String` | `std::string foo(int32_t a)` |
| `val x: T?` | `std::optional<T> x` |
| `List<T>` | `std::vector<T>` |
| `Map<K, V>` | `std::unordered_map<K, V>` |
| `{ x: Int -> x * 2 }` | `[&](int32_t x) { … }` |
| `x?.foo()` | `ktox::safe_call(x, [&](auto& __it) { … })` |
| `a..b` | `ktox::range(a, b)` |

The **`ktox-lib.hpp`** runtime header (shipped with the plugin) provides:

- `ktox::range` / `ktox::range_until` — iterable range types for Kotlin's `..` / `..<`
- `ktox::safe_call` / `ktox::safe_get` — null-safe optional accessors
- `ktox::contains` — generic `in` / `!in` operator
- `ktox::println` / `ktox::print` — Kotlin `println` / `print`
- `ktox::also` / `ktox::let` / `ktox::takeIf` / `ktox::apply` — scope functions
- `ktox::Any` — base type for `kotlin.Any`

---

## Language Coverage

See the [Language Coverage](LANGUAGE_COVERAGE.md) page for a complete feature-by-feature reference, including which Kotlin constructs are **fully supported**, which have **semantic differences**, and which are **not yet supported** with suggested workarounds.

---

## Known Limitations (summary)

1. **`?:` (Elvis operator)** — fully supported; maps to `.value_or()` for nullable types.
2. **Extension functions** — the receiver is added as a first `self` parameter; call sites use free-function syntax automatically.
3. **`data class`** — generates `operator==`, `toString()`, `copy()`, and `componentN()` methods.
4. **String templates** — uses `std::to_string()` which only works for numeric types; custom types need explicit `toString()`.
5. **`finally`** — emitted as a trailing comment block, not as a guaranteed-execution block; use RAII instead.
