# Kotlin-to-C++ Language Coverage

This page is the authoritative reference for what Kotlin language features are supported, partially supported, or unsupported by the **ktox-cpp** transpiler.

> **Key**: ✅ Fully supported · ⚠️ Partial / semantic difference · ❌ Not supported

---

## Table of Contents

1. [Primitive Types & Literals](#1-primitive-types--literals)
2. [Strings](#2-strings)
3. [Variables & Properties](#3-variables--properties)
4. [Operators](#4-operators)
5. [Control Flow](#5-control-flow)
6. [Functions](#6-functions)
7. [Null Safety](#7-null-safety)
8. [Collections](#8-collections)
9. [Classes & Objects](#9-classes--objects)
10. [Inheritance & Interfaces](#10-inheritance--interfaces)
11. [Generics](#11-generics)
12. [Lambdas & Higher-Order Functions](#12-lambdas--higher-order-functions)
13. [Scope Functions](#13-scope-functions)
14. [Exception Handling](#14-exception-handling)
15. [Coroutines](#15-coroutines)
16. [Standard Library](#16-standard-library)
17. [Annotations](#17-annotations)
18. [Type Aliases](#18-type-aliases)
19. [Destructuring](#19-destructuring)
20. [Type Checks & Casts](#20-type-checks--casts)
21. [Multifile / Package](#21-multifile--package)

---

## 1. Primitive Types & Literals

| Kotlin | C++ | Status | Notes |
|--------|-----|--------|-------|
| `Int` | `int32_t` | ✅ | |
| `Long` | `int64_t` | ✅ | |
| `Short` | `int16_t` | ✅ | |
| `Byte` | `int8_t` | ✅ | |
| `Float` | `float` | ✅ | |
| `Double` | `double` | ✅ | |
| `Boolean` | `bool` | ✅ | |
| `Char` | `char` | ✅ | |
| `String` | `std::string` | ✅ | |
| `Unit` | `void` | ✅ | |
| `Any` | `ktox::Any` | ✅ | Base struct with virtual destructor |
| `Nothing` | `void` | ⚠️ | No `[[noreturn]]` attribute emitted |
| `Number` | `double` | ✅ | |
| Integer literal `42L` | `42` | ✅ | `L` suffix stripped |
| Float literal `3.14f` | `3.14` | ✅ | `f`/`F` suffix stripped |
| Binary literal `0b1010` | `0b1010` | ✅ | C++14 binary literals supported natively |
| Hex literal `0xFF` | `0xFF` | ✅ | |
| Underscore separators `1_000_000` | `1000000` | ⚠️ | Stripped; not valid C++ |
| `null` | `std::nullopt` | ✅ | |

---

## 2. Strings

| Feature | Status | C++ output | Notes |
|---------|--------|-----------|-------|
| String literals `"foo"` | ✅ | `"foo"` | |
| Escape sequences | ✅ | Passed through | |
| `+` concatenation | ✅ | `+` operator | Requires `std::string` operands |
| Simple template `"$x"` | ✅ | `"..." + ktox::toString(x) + "..."` | Works for any type with `operator<<` (including `std::string`, numerics, custom types) |
| Block template `"${expr}"` | ✅ | `"..." + ktox::toString(expr) + "..."` | Same as above |
| Raw strings `"""..."""` | ⚠️ | Treated as regular string; newlines preserved | Indentation trimming not applied |
| String methods | ❌ | Not mapped | `uppercase()`, `trim()`, `split()`, etc. are emitted as unresolved method calls. Use `std::string` algorithms directly or provide a custom wrapper. |
| String template with custom types | ✅ | `ktox::toString(obj)` | Works for any type implementing `operator<<` |

**Example:**

```kotlin
fun greet(name: String): String {
    return "Hello, $name!"
}
```

```cpp
std::string greet(std::string name) {
    return "Hello, " + ktox::toString(name) + "!";
    // ✅ ktox::toString works for any streamable type, including std::string
}
```

---

## 3. Variables & Properties

| Feature | Status | C++ output | Notes |
|---------|--------|-----------|-------|
| `val x = 42` | ✅ | `const auto x = 42;` | |
| `var x = 0` | ✅ | `auto x = 0;` | |
| `val x: Int = 42` | ✅ | `const int32_t x = 42;` | |
| `var x: Int` (no init) | ✅ | `int32_t x;` | Uninitialized — undefined behaviour in C++ if read before write |
| Top-level `val` / `var` | ✅ | File-scope constant / variable | |
| `lateinit var` | ⚠️ | Emitted as uninitialized field | No lazy-init semantics; must be assigned before use |
| Computed property `get()` | ✅ | Getter emitted as `RetType getPropName() const` member function | |
| Backing field `field` | ✅ | `__propName_field` backing member emitted; getter/setter use it | |
| Delegated property `by lazy` | ✅ | `mutable std::optional<T> __name_lazy` + cached `getName() const` getter | |
| Delegated property `by Delegates.*` | ❌ | Not supported | |
| Property `@NativeName` | ✅ | Emitted under the annotated name | |
| Property `@ReplaceReferencesWithLiteral` | ✅ | Replaced with inline literal | |

---

## 4. Operators

### Arithmetic & Comparison

| Kotlin | C++ | Status |
|--------|-----|--------|
| `+`, `-`, `*`, `/`, `%` | `+`, `-`, `*`, `/`, `%` | ✅ |
| `==`, `!=` | `==`, `!=` | ✅ |
| `===`, `!==` (identity) | `==`, `!=` | ✅ (no pointer identity) |
| `&&`, `\|\|` | `&&`, `\|\|` | ✅ |
| `!` | `!` | ✅ |
| `<`, `>`, `<=`, `>=` | `<`, `>`, `<=`, `>=` | ✅ |
| `=`, `+=`, `-=`, `*=`, `/=`, `%=` | same | ✅ |
| `++`, `--` (prefix) | `++x`, `--x` | ✅ |
| `++`, `--` (postfix) | `x++`, `x--` | ✅ |
| `..` range | `ktox::range(a, b)` | ✅ |
| `..<` until | `ktox::range_until(a, b)` | ✅ |
| `to` (Pair) | `std::make_pair(a, b)` | ✅ |
| `in` / `!in` | `ktox::contains(c, v)` / `!ktox::contains(c, v)` | ✅ |
| `?:` (Elvis) | ✅ | `x.value_or(default)` | Mapped to `.value_or()` for `std::optional`; if the left-hand side is not nullable, emits a ternary. |

### Bitwise (Kotlin stdlib infix functions)

| Kotlin | C++ | Status |
|--------|-----|--------|
| `and` | `&` | ✅ |
| `or` | `\|` | ✅ |
| `xor` | `^` | ✅ |
| `shl` | `<<` | ✅ |
| `shr` | `>>` | ✅ |
| `ushr` | `static_cast<uint64_t>(x) >> n` | ✅ |

### Operator Overloads

| Feature | Status | Notes |
|---------|--------|-------|
| `operator fun plus/minus/times/div/rem` | ✅ | Method body transpiled + free `operator+/-/*//%` emitted | Unary variants also supported. |
| `operator fun compareTo` | ✅ | All four relational operators (`<`, `<=`, `>`, `>=`) emitted as free functions | |
| `operator fun get/set` | ✅ | `operator[]` emitted as free functions | |
| `operator fun invoke` | ⚠️ | Method emitted; not wired to `operator()`. |
| User-defined infix functions | ✅ | Top-level infix: `infixFn(a, b)`. Member infix: `a.infixFn(b)`. | |

---

## 5. Control Flow

| Feature | Status | C++ output | Notes |
|---------|--------|-----------|-------|
| `if` / `else if` / `else` (statement) | ✅ | `if (...) { } else if (...) { } else { }` | |
| `if` as expression | ✅ | Ternary `(cond ? a : b)` | |
| `when` (switch, subject) | ✅ | `if / else if` chain | |
| `when` as expression | ✅ | IIFE: `[&]() { if … return …; }()` | |
| `when` with `is` check | ✅ | `dynamic_cast<T*>(&subject) != nullptr` | Requires polymorphic (virtual) type |
| `when` with range `in` | ✅ | `ktox::contains(range, subject)` | |
| `when` without subject | ✅ | Each condition as standalone expression | |
| `for (x in collection)` | ✅ | `for (auto& x : collection)` | |
| `for (i in a..b)` | ✅ | `for (auto i = a; i <= b; i += 1)` | C-style loop |
| `for (i in a until b)` | ✅ | `for (auto i = a; i < b; i += 1)` | C-style loop |
| `for (i in a downTo b)` | ✅ | `for (auto i = a; i >= b; i -= 1)` | C-style decrementing loop |
| `for (i in a..b step n)` | ✅ | `for (auto i = a; i <= b; i += n)` | C-style loop with custom step |
| `for (i in a downTo b step n)` | ✅ | `for (auto i = a; i >= b; i -= n)` | |
| `while` | ✅ | `while (cond) { }` | |
| `do…while` | ✅ | `do { } while (cond);` | |
| `break` | ✅ | `break;` | |
| `continue` | ✅ | `continue;` | C++ supports it natively |
| `return` | ✅ | `return expr;` | |
| Labeled `break@label` / `continue@label` | ⚠️ | Label stripped; emits unlabeled `break`/`continue` | Only innermost loop is targeted |
| Labeled `return@label` | ⚠️ | Emitted as plain `return`; label ignored | |

**Example — `when` as expression:**

```kotlin
fun describe(x: Int): String = when (x) {
    0 -> "zero"
    1 -> "one"
    else -> "other"
}
```

```cpp
std::string describe(int32_t x) {
    return [&]() {
        if (x == 0) {
            return "zero";
        }
        else if (x == 1) {
            return "one";
        }
        else {
            return "other";
        }
    }();
}
```

---

## 6. Functions

| Feature | Status | C++ output | Notes |
|---------|--------|-----------|-------|
| Top-level function | ✅ | `RetType name(params)` | |
| Member function | ✅ | Emitted inside the class body under `public:` | |
| Generic function `<T>` | ✅ | `template <typename T>` line prepended | |
| Expression body `fun f() = expr` | ✅ | `{ return expr; }` | |
| Declaration-only `fun f()` (no body) | ✅ | `RetType f(params);` (forward declaration) | |
| `@NativeName` | ✅ | Function emitted under the annotated name | |
| `@ReplaceReferencesWithLiteral` | ✅ | Function not emitted; references inlined | |
| Extension function | ✅ | Receiver type added as first `self` parameter; call sites emit `fn(receiver, args)` | `fun String.shout()` → `std::string shout(std::string self)` |
| `infix fun` member | ✅ | Top-level infix: `infixFn(a, b)`. Member infix: `a.infixFn(b)`. | |
| Default parameter values | ✅ | `= defaultExpr` appended in C++ parameter declaration | |
| Named arguments | ❌ | Ignored; positional only | |
| `vararg` parameters | ✅ | Emitted as `std::initializer_list<T> name` | |
| `inline fun` | ✅ | `inline` keyword prepended to function signature | |
| `tailrec fun` | ⚠️ | Emitted as regular recursion | |
| `suspend fun` | ❌ | Not supported | See §15. |
| `operator fun` | ✅ | Free operator overloads emitted after the class | See §4. |

---

## 7. Null Safety

| Feature | Status | C++ output | Notes |
|---------|--------|-----------|-------|
| Nullable type `T?` | ✅ | `std::optional<T>` | |
| Non-null assertion `x!!` | ✅ | `x.value()` | Throws `std::bad_optional_access` at runtime if empty |
| Safe call `x?.method()` | ✅ | `ktox::safe_call(x, [&](auto& __it) { return __it.method(); })` | Returns `std::optional` |
| Safe property `x?.prop` | ✅ | `ktox::safe_get(x, [&](auto& __it) { return __it.prop; })` | Returns `std::optional` |
| Elvis `x ?: default` | ✅ | `x.value_or(default)` | Mapped to `.value_or()` for nullable types. |
| Smart cast after null check | ⚠️ | No change; C++ does not narrow `std::optional` | Dereference with `*x` or `x.value()` after the null check. |
| `null` literal | ✅ | `std::nullopt` | |

---

## 8. Collections

| Feature | Status | C++ output | Notes |
|---------|--------|-----------|-------|
| `listOf(...)` / `mutableListOf(...)` | ✅ | `std::vector<T>{...}` | |
| `mapOf(...)` / `mutableMapOf(...)` | ✅ | `std::unordered_map<K,V>{...}` | |
| `setOf(...)` / `mutableSetOf(...)` | ✅ | `std::unordered_set<T>{...}` | |
| `emptyList()` / `emptyMap()` | ✅ | `std::vector<T>{}` / `std::unordered_map<K,V>{}` | |
| `Pair(a, b)` / `a to b` | ✅ | `std::make_pair(a, b)` | |
| `Triple(a, b, c)` | ✅ | `std::tuple<A,B,C>{a,b,c}` | |
| `list[i]` | ✅ | `list[i]` | C++ `std::vector` is 0-indexed — same as Kotlin |
| `map[key]` | ✅ | `map[key]` | |
| `list.size` | ⚠️ | Emitted as method call `list.size()` | Kotlin `size` is a property; C++ `size()` is a method — call site compiles correctly |
| Kotlin collection methods (`forEach`, `map`, `filter`, …) | ❌ | Not mapped | Emitted as unresolved method calls. Use `std::for_each`, `std::transform`, `std::copy_if`, etc., or provide a header. |
| `Array` / `IntArray` etc. | ✅ | `std::vector<T>` | |

---

## 9. Classes & Objects

| Feature | Status | C++ output | Notes |
|---------|--------|-----------|-------|
| `class Foo(val x: Int)` | ✅ | `class Foo { public: int32_t x; Foo(int32_t x) : x(x) {} };` | |
| `class Foo` (no constructor) | ✅ | `class Foo { public: };` | |
| Member functions | ✅ | Emitted inside the class body under `public:` | |
| `data class` | ✅ | Generates `operator==`, `toString()`, `copy()`, `componentN()` after the constructor | No `hashCode()` equivalent. |
| `open class` | ✅ | Virtual methods and `virtual ~ClassName() = default;` emitted | Methods in an open class are marked `virtual`. |
| `abstract class` | ✅ | Abstract methods emitted as pure virtual (`= 0`); virtual destructor added | |
| `sealed class` | ⚠️ | Emitted as abstract class; subclass hierarchy not enforced | No exhaustiveness check. Subclasses are independent classes. |
| `enum class` | ✅ | `enum class Name { ENTRY, … };` | No ordinal or `values()` |
| `object` declaration | ✅ | Singleton via `static T& instance()` | Meyer's singleton; still uses `struct`. |
| `companion object` | ✅ | Members emitted directly into the enclosing class | |
| `inner class` | ❌ | Not supported | Outer pointer not captured. Workaround: pass the outer object as a constructor parameter. |
| Secondary constructors | ❌ | Not supported | Workaround: use factory functions. |
| `value class` / `inline class` | ❌ | Not supported | |
| Primary constructor `init {}` | ✅ | Statements emitted in the constructor body | |

**Example — class:**

```kotlin
class Person(val name: String, val age: Int)
```

```cpp
class Person {
public:
    std::string name;
    int32_t age;

    Person(std::string name, int32_t age) : name(name), age(age) {}

};
```

**Example — object singleton:**

```kotlin
object Config {
    val maxSize = 100
}
```

```cpp
struct Config {
    static Config& instance() {
        static Config inst;
        return inst;
    }

    static auto maxSize = 100;
    // ⚠️ 'static auto' is not valid C++.
    // The transpiler does not infer the type from the RHS.
    // Fix: static const int32_t maxSize = 100;
};
```

---

## 10. Inheritance & Interfaces

| Feature | Status | C++ output | Notes |
|---------|--------|-----------|-------|
| Single inheritance `class B : A(args)` | ✅ | `class B : public A` | Arguments to super constructor are dropped — the super constructor is not called in C++. Provide it explicitly in the initializer list. |
| Interface | ✅ | `class` with pure virtual (`= 0`) methods and virtual destructor | |
| Multiple interface implementation | ⚠️ | Only the first `KtSuperTypeCallEntry` super type is used; additional interfaces are dropped | Provide them manually with multiple inheritance. |
| `override fun` | ✅ | Method emitted with `virtual` keyword | Methods with `override` are marked `virtual` in C++. |
| `super.method()` | ⚠️ | Emitted as `super.method()` — not valid C++ | Use `Base::method(this_args)` syntax. |
| `is` / `!is` check | ⚠️ | `dynamic_cast<T*>(&expr) != nullptr` | Requires the type to have at least one virtual function. Does not work for value types. |
| `as` cast | ✅ | `static_cast<T>(expr)` | Unsafe; no runtime check. |
| `as?` safe cast | ⚠️ | `dynamic_cast<T*>(&expr)` | Returns a pointer; nullable semantics differ from Kotlin. |

---

## 11. Generics

| Feature | Status | C++ output | Notes |
|---------|--------|-----------|-------|
| Generic class `class Foo<T>` | ✅ | `template <typename T> class Foo` | |
| Generic function `fun <T> foo()` | ✅ | `template <typename T> RetType foo(…)` | |
| Type argument inference | ✅ | Emitted explicitly at call site when present | |
| Bounded type parameter `<T : Comparable<T>>` | ⚠️ | Bound is dropped; `typename T` only | Use `requires` (C++20) manually. |
| Reified type parameters | ❌ | Not supported | Workaround: pass `std::type_info&` or a template argument explicitly. |
| `*` (star projection) | ⚠️ | Emitted as-is; may not compile | Replace with a concrete type or `auto`. |

---

## 12. Lambdas & Higher-Order Functions

| Feature | Status | C++ output | Notes |
|---------|--------|-----------|-------|
| Lambda `{ x -> expr }` | ✅ | `[&](auto x) { … }` | |
| Lambda with typed params `{ x: Int -> expr }` | ✅ | `[&](int32_t x) { … }` | |
| Lambda with implicit `it` | ⚠️ | `it` name preserved but not implicitly declared | The generated `[&]() { … }` lambda has no `it` parameter; `it` references will fail to compile. Declare the parameter explicitly: `{ it -> … }`. |
| Capturing outer variables | ✅ | `[&](…)` — capture-all by reference | |
| Function type `(A) -> B` | ✅ | `std::function<B(A)>` | Mapped to `std::function`; `Unit` return → `void` |
| Function type `(A, B) -> C` | ✅ | `std::function<C(A, B)>` | Multi-parameter function types supported |
| SAM conversion | ❌ | Not supported | |
| Trailing lambda | ✅ | Lambda argument placed last | |
| Block expression `run { }` | ✅ | `[&]() { … }()` IIFE | |
| Destructuring lambda `{ (k, v) -> }` | ❌ | Not supported | |

---

## 13. Scope Functions

The `ktox-lib.hpp` header provides C++ equivalents for Kotlin's scope functions:

| Kotlin | C++ (ktox-lib.hpp) | Status | Notes |
|--------|-------------------|--------|-------|
| `obj.also { it -> … }` | `ktox::also(obj, [&](auto& it) { … })` | ✅ | Returns the object |
| `obj.let { it -> … }` | `ktox::let(obj, [&](auto& it) { return …; })` | ✅ | Returns lambda result |
| `obj.takeIf { it -> … }` | `ktox::takeIf(obj, [&](auto it) { return …; })` | ✅ | Returns `std::optional` |
| `obj.apply { … }` | `ktox::apply(obj, [&](auto& self) { … })` | ✅ | Returns the object |
| `with(obj) { … }` | ✅ | `ktox::run(obj, [&](auto& self) { … })` | Mapped to `ktox::run` (added in ktox-lib.hpp) |
| `obj.run { … }` | ✅ | `ktox::run(obj, [&](auto& self) { return …; })` | Returns lambda result |
| `run { … }` | ⚠️ | Block expression IIFE: `[&]() { … }()` | Only works when the block has no explicit `run` call site. |
| `takeUnless { }` | ❌ | Not mapped | Rewrite as `ktox::takeIf(obj, [&](auto& it) { return !pred(it); })`. |

!!! note
    Scope functions are automatically transpiled: `obj.let { … }`, `obj.also { … }`, `obj.apply { … }`, `obj.run { … }`, `obj.takeIf { … }`, and `with(obj) { … }` are each mapped to the corresponding `ktox::` free function. The implicit `it` parameter in `let`/`also`/`takeIf` is emitted as `auto& it`; `apply`/`run` use `auto& self` (bound to `this` in the body).

---

## 14. Exception Handling

| Feature | Status | C++ output | Notes |
|---------|--------|-----------|-------|
| `try { }` | ✅ | `try { }` | |
| `catch (e: ExceptionType)` | ✅ | `catch (ExceptionType& e)` | Type mapped via the standard type-mapping table |
| `catch (e: Exception)` | ✅ | `catch (Exception& e)` | If `Exception` is not in scope, include the appropriate header. |
| Multiple `catch` blocks | ✅ | Sequential `catch` clauses | |
| `finally { }` | ⚠️ | Emitted as a **comment + trailing block**, not guaranteed to execute | C++ has no `finally`; use RAII destructors. The emitted code runs unconditionally after the `catch` block **only when no exception is thrown**. |
| `throw expr` | ✅ | `throw expr;` | |
| `throw` (bare rethrow) | ✅ | `throw std::runtime_error("exception");` | |

**Example — try/catch/finally:**

```kotlin
fun test() {
    try {
        val x = 1
    } catch (e: Exception) {
        println(e)
    } finally {
        println("done")
    }
}
```

```cpp
auto test() {
    try {
        const auto x = 1;
    }
    catch (Exception& e) {
        ktox::println(e);
    }
    // finally:   ⚠️ Not truly guaranteed to execute
    ktox::println("done");
}
```

---

## 15. Coroutines

| Feature | Status | Notes |
|---------|--------|-------|
| `suspend fun` | ❌ | Not supported |
| `async { }` / `await()` | ❌ | Not supported |
| `Flow` / `Channel` | ❌ | Not supported |
| `launch` / `runBlocking` | ❌ | Not supported |

**Workaround:** Use C++ native threading (`std::thread`, `std::async`, `std::future`) or a C++ coroutines library (C++20 `co_await` / `co_yield`) and map function calls via `@NativeName`.

---

## 16. Standard Library

| Feature | Status | Notes |
|---------|--------|-------|
| `println(x)` / `print(x)` | ✅ | Mapped to `ktox::println` / `ktox::print` (uses `std::cout`) |
| `kotlin.math.*` | ❌ | Not mapped; use `<cmath>` directly |
| `kotlin.random.*` | ❌ | Not mapped; use `<random>` |
| `kotlin.uuid.*` | ❌ | Not mapped |
| `kotlin.time.*` | ❌ | Not mapped |
| `kotlinx.datetime.*` | ❌ | Not mapped; use `<chrono>` |
| String functions | ❌ | Not mapped; use `std::string` member functions |
| Collection functions (`forEach`, `map`, `filter`, …) | ❌ | Not mapped; use `<algorithm>` |

---

## 17. Annotations

| Annotation | Status | Notes |
|-----------|--------|-------|
| `@NativeName("cppName")` | ✅ | Overrides the emitted C++ name for functions and properties |
| `@ReplaceReferencesWithLiteral` | ✅ | Inlines a literal value wherever this symbol is referenced |
| `@Suppress` | ✅ | Passed through (no-op at C++ level) |
| JVM annotations (`@JvmStatic`, etc.) | ⚠️ | Ignored | No JVM runtime |
| `@Serializable` | ❌ | Not supported |

---

## 18. Type Aliases

| Feature | Status | C++ output | Notes |
|---------|--------|-----------|-------|
| `typealias Alias = SomeType` | ✅ | `using Alias = CppType;` | Type is fully mapped through the standard type table |
| `typealias StringList = List<String>` | ✅ | `using StringList = std::vector<std::string>;` | Generic types fully mapped |
| `typealias Fn = (Int) -> String` | ✅ | `using Fn = std::function<std::string(int32_t)>;` | Function types mapped to `std::function` |
| Generic typealias `typealias Pair2<A, B> = Pair<A, B>` | ✅ | `template <typename A, typename B> using Pair2 = std::pair<A, B>;` | Type parameters emitted as `template <typename …>` |

---

## 19. Destructuring

| Feature | Status | C++ output | Notes |
|---------|--------|-----------|-------|
| `val (a, b) = pair` | ✅ | `const auto [a, b] = pair;` | C++17 structured bindings; requires C++17 or later |
| `var (a, b) = pair` | ✅ | `auto [a, b] = pair;` | Mutable structured binding |
| `val (a, _) = pair` | ✅ | `const auto [a, __ktox_u1] = pair;` | Discarded entries replaced with `__ktox_uN` placeholder |
| `for ((k, v) in map)` | ⚠️ | `for (auto& (k, v) : map)` — not valid C++ | Destructuring in `for` loop headers is not yet supported |
| `val (a, b) = listOf(1, 2)` | ✅ | `const auto [a, b] = listOf(1, 2);` | Works if the type supports C++17 structured bindings |
| `componentN()` on data class | ✅ | Auto-generated `auto componentN() const { return fieldN; }` methods | |

---

## 20. Type Checks & Casts

| Feature | Status | C++ output | Notes |
|---------|--------|-----------|-------|
| `x is T` | ⚠️ | `(dynamic_cast<T*>(&x) != nullptr)` | Requires `T` to be polymorphic (at least one virtual function). Does not work for value types, primitives, or `std::string`. |
| `x !is T` | ⚠️ | `!(dynamic_cast<T*>(&x) != nullptr)` | Same limitation |
| `x as T` | ✅ | `static_cast<T>(x)` | Unsafe — no runtime check |
| `x as? T` | ⚠️ | `dynamic_cast<T*>(&x)` | Returns a raw pointer, not `std::optional<T>` |
| Smart cast | ❌ | Not generated | After an `is` check, the variable is not narrowed. Dereference the `dynamic_cast` pointer manually. |

---

## 21. Multifile / Package

| Feature | Status | Notes |
|---------|--------|-------|
| `package com.example` | ✅ | Emitted as nested namespaces |
| `import` statements | ✅ | Converted to `#include "path/to/file.hpp"` |
| `import` of `kotlin.*` / `kotlinx.*` | ✅ (skipped) | These packages are silently excluded from `#include` generation |
| Custom `symbolIndex` mapping | ✅ | Map a fully-qualified Kotlin symbol to a custom header path |
| `rootNamespace` stripping | ✅ | Strips a common namespace prefix from include paths |
| `internal` visibility | ⚠️ | Ignored; all symbols are emitted in the target namespace |
| `private` to file | ⚠️ | Not enforced in C++ |

---

## Summary of Known Issues

The following issues will cause the generated C++ code to **fail to compile** without manual fixes:

1. **`finally` block** — emitted as a comment + trailing code, not as a guaranteed-execution block. Use RAII destructors.
2. **String templates with non-`operator<<` types** — `ktox::toString(obj)` is used for all string template expansions. Works for any type with `operator<<` (numerics, `std::string`, custom structs that implement it).
3. **`object` companion static fields** — emitted as `static auto name = value;` which is not valid C++. Specify the type explicitly.
4. **Destructuring in `for` loop headers** — `for ((k, v) in map)` is not yet transpiled to C++17 `for (auto& [k, v] : map)`. Destructuring in local `val`/`var` declarations is fully supported.
5. **Scope function implicit `it`** — Scope functions (`let`, `also`, `takeIf`) automatically use `it` as the default lambda parameter name. If you declare an explicit parameter name, that name is used instead. For `apply`/`run`, `this` in the body is re-aliased to `self`.
6. **`is` type check on non-polymorphic types** — `dynamic_cast` requires a virtual function table. Ensure at least one `virtual` method exists.
7. **`super.method()`** — emitted verbatim; invalid C++. Use `Base::method(args)`.
8. **Named arguments** — argument names are ignored; all arguments are passed positionally. Reorder arguments to match the C++ parameter order if you used named arguments out of order in Kotlin.
9. **`sealed class` subclass enforcement** — sealed classes are emitted as abstract classes; the compiler does not enforce that all subclasses are declared in the same file.
