# ktox-cpp

The **Kotlin → C++** transpiler, built on top of `ktox-core`.

## Responsibility

This module owns exactly one thing: **how to render Kotlin constructs as valid C++**.

It does **not** decide:
- Which declarations to skip or expand (that is `ktox-core`'s job)
- When to traverse companion objects (core does it)
- Which annotations suppress a declaration (core checks `@ReplaceReferencesWithLiteral`)

It **does** decide:
- `class Foo(val x: Int)` → `class Foo { public: int32_t x; Foo(int32_t x) : x(x) {} };`
- `open class` → virtual methods + `virtual ~Foo() = default;`
- `abstract class` → pure virtual (`= 0`) methods + virtual destructor
- `data class` → `operator==`, `toString()`, `copy()`, `componentN()` generated
- `interface` → `class` with pure-virtual methods and virtual destructor
- `null` → `std::nullopt`
- `T?` → `std::optional<T>`
- `?:` → `.value_or(default)`
- `?.method()` → `ktox::safe_call(receiver, [&](auto& __it) { return __it.method(); })`
- Extension functions → free functions with receiver as first `self` parameter
- `for (i in a..b)` → C-style `for` loop
- etc.

## The rule

> **This module ONLY overrides methods to provide target-language text.  
> It NEVER makes Kotlin-semantic decisions.**

If you are about to write logic that asks "is this a companion object?" or "should this declaration be skipped?" — that question belongs in `ktox-core`, not here.

## Runtime library

The transpiler includes a C++ header `ktox-lib.hpp` alongside generated code. It provides:

- `ktox::safe_call` / `ktox::safe_get` — safe-call (`?.`) operator support
- `ktox::range` / `ktox::range_until` — range construction
- `ktox::contains` — `in` operator support
- `ktox::Any` — base class with virtual destructor (maps to Kotlin `Any`)

## Key classes

| Class | Purpose |
|-------|---------|
| `CppFileTranspiler` | Top-level file structure, type mapping, param building |
| `CppClassTranspiler` | Class/interface/enum → proper C++ OO (`class`, virtual, data methods) |
| `CppFunctionTranspiler` | Named function rendering, virtual/inline modifiers, extension-function `self` |
| `CppPropertyTranspiler` | Property rendering |
| `CppExpressionTranspiler` | All expressions, including safe-call chains |
| `CppBinaryExpressionTranspiler` | Binary operators including `.value_or()` for elvis |
| `CppWhenTranspiler` | `when` → `switch`/if-else chain |
| `CppObjectTranspiler` | Object declarations → singleton pattern |

## Type mapping

| Kotlin | C++ |
|--------|-----|
| `Int` | `int32_t` |
| `Long` | `int64_t` |
| `Double` | `double` |
| `Boolean` | `bool` |
| `String` | `std::string` |
| `T?` | `std::optional<T>` |
| `List<T>` | `ktox::List<T>`, a reference to one shared `std::vector<T>` |
| `Map<K,V>` | `ktox::LinkedMap<K,V>`, a reference to one insertion-ordered map |
| `Unit` | `void` |
| `Any` | `ktox::Any` |
