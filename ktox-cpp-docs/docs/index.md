---
hide:
  - navigation
---

# ktox-cpp

<p align="center">
  <img src="assets/ktox.png" alt="ktox logo" width="192">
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
- `ktox::contains` — generic `in` / `!in` operator + substring check for `std::string`
- `ktox::toString` — universal `operator<<`-based to-string conversion (replaces `std::to_string`)
- `ktox::println` / `ktox::print` — Kotlin `println` / `print`
- `ktox::also` / `ktox::let` / `ktox::takeIf` / `ktox::apply` / `ktox::with` — scope functions
- `ktox::Any` — base type for `kotlin.Any`
- **Collection operations**: `flatMap`, `zip`, `take`, `drop`, `takeWhile`, `dropWhile`, `distinct`, `sum`, `sumOf`, `fold`, `reduce`, `forEachIndexed`, `mapIndexed`, `filterIndexed`, `groupBy`, `associateBy`, `sortedBy`, `sortedByDescending`, `minByOrNull`, `maxByOrNull`, `flatten`, `toMap`, `concat`
- **Map helpers**: `containsValue`, `getOrDefault`, `getOrElse`, `mapValues`, `mapKeys`, `filterKeys`, `filterValues`, `keys`, `values`
- **String utilities**: `is_blank`, `pad_start`, `pad_end`, `remove_prefix`, `remove_suffix`, `str_repeat`

---

## Language Coverage

See the [Language Coverage](LANGUAGE_COVERAGE.md) page for a complete feature-by-feature reference, including which Kotlin constructs are **fully supported**, which have **semantic differences**, and which are **not yet supported** with suggested workarounds.

---

## Known Limitations (summary)

1. **`?:` (Elvis operator)** — fully supported; maps to `.value_or()` for nullable types.
2. **Extension functions** — the receiver is added as a first `self` parameter; call sites use free-function syntax automatically.
3. **`data class`** — generates `operator==`, `toString()`, `copy()`, and `componentN()` methods.
4. **String templates** — uses `ktox::toString()` which works for any `operator<<` type, including `std::string`, numerics, and custom structs.
5. **`finally`** — emitted as a trailing comment block, not as a guaranteed-execution block; use RAII instead.
6. **`val` + mutable collections** — `val m = mutableMapOf<K,V>()` emits `const auto m = …` which prevents element insertion. Use `var` for mutable collections.
7. **`try` as expression** — `val x = try { … } catch { … }` emits `/* unsupported */`. Restructure to a `var` + `try` block statement.
