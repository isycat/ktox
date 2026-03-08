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
18. [Destructuring](#18-destructuring)
19. [Type Checks & Casts](#19-type-checks--casts)
20. [Multifile / Package](#20-multifile--package)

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
| `Nothing` | `void` | ✅ | `[[noreturn]]` attribute emitted on the function |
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
| Simple template `"$x"` | ✅ | `"..." + ktox::toString(x) + "..."` | Works for any type with `operator<<` including `std::string`, numerics, and custom structs |
| Block template `"${expr}"` | ✅ | `"..." + ktox::toString(expr) + "..."` | Same coverage as simple template |
| Raw strings `"""..."""` | ⚠️ | Treated as regular string; newlines preserved | Indentation trimming not applied |
| `.length` property | ✅ | `.size()` | Mapped to `std::string::size()` |
| `.uppercase()` / `.toUpperCase()` | ✅ | `ktox::to_upper(s)` | |
| `.lowercase()` / `.toLowerCase()` | ✅ | `ktox::to_lower(s)` | |
| `.trim()` | ✅ | `ktox::trim(s)` | |
| `.trimStart()` | ✅ | `ktox::ltrim(s)` | |
| `.trimEnd()` | ✅ | `ktox::rtrim(s)` | |
| `.startsWith(prefix)` | ✅ | `ktox::starts_with(s, prefix)` | |
| `.endsWith(suffix)` | ✅ | `ktox::ends_with(s, suffix)` | |
| `.replace(old, new)` | ✅ | `ktox::replace_all(s, old, new)` | Replaces all occurrences |
| `.split(delimiter)` | ✅ | `ktox::split(s, delimiter)` → `std::vector<std::string>` | |
| `.substring(start)` | ✅ | `s.substr(start)` | |
| `.substring(start, end)` | ✅ | `s.substr(start, end - start)` | |
| `.indexOf(sub)` | ✅ | `s.find(sub)` | Returns `size_t` (not `Int`) |
| `.contains(sub)` | ✅ | `s.find(sub) != std::string::npos` | |
| `.toInt()` | ✅ | `std::stoi(s)` | Throws on invalid input |
| `.toDouble()` | ✅ | `std::stod(s)` | |
| `.toFloat()` | ✅ | `std::stof(s)` | |
| `.toLong()` | ✅ | `std::stol(s)` | |
| `.isBlank()` | ✅ | `ktox::is_blank(s)` | |
| `.isNotBlank()` | ✅ | `!ktox::is_blank(s)` | |
| `.isNullOrBlank()` | ✅ | `!opt.has_value() \|\| ktox::is_blank(opt.value())` | For nullable strings |
| `.padStart(n)` / `.padStart(n, c)` | ✅ | `ktox::pad_start(s, n)` / `ktox::pad_start(s, n, c)` | |
| `.padEnd(n)` / `.padEnd(n, c)` | ✅ | `ktox::pad_end(s, n)` / `ktox::pad_end(s, n, c)` | |
| `.removePrefix(p)` | ✅ | `ktox::remove_prefix(s, p)` | |
| `.removeSuffix(p)` | ✅ | `ktox::remove_suffix(s, p)` | |
| `.repeat(n)` | ✅ | `ktox::str_repeat(s, n)` | |
| `.lines()` | ✅ | `ktox::split(s, "\n")` | |
| `.trimMargin()` / `.trimIndent()` | ✅ | `ktox::trim(s)` | Approximation: trims all whitespace |
| `.reversed()` (String) | ✅ | `ktox::reversed(s)` | Uses `std::string` overload in ktox-lib.hpp |
| `.toString()` | ✅ | `ktox::toString(x)` | Works for any streamable type including `std::string` |

**Example:**

```kotlin
fun greet(name: String): String {
    return "Hello, $name!"
}
```

```cpp
std::string greet(std::string name) {
    return std::string("Hello, ") + ktox::toString(name) + "!";
}
```

---

## 3. Variables & Properties

| Feature | Status | C++ output | Notes |
|---------|--------|-----------|-------|
| `val x = 42` | ✅ | `const auto x = 42;` | |
| `var x = 0` | ✅ | `auto x = 0;` | |
| `val x: Int = 42` | ✅ | `const int32_t x = 42;` | |
| `var x: Int` (no init) | ✅ | `int32_t x;` | Uninitialized — undefined behavior in C++ if read before write |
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
| `operator fun get/set` | ⚠️ | `operator fun get` → `operator[]` free function; `operator fun set` is **not** emitted as `operator[]` (C++ subscript operator cannot take two arguments — the `set` method remains callable as `a.set(k, v)`) | |
| `operator fun invoke` | ✅ | Method renamed to `operator()` inside the class body; object is callable via `obj(args)` syntax | No free-function overload — `operator()` must be a member function in C++ |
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
| `for ((k, v) in map)` | ✅ | `for (auto& [k, v] : map)` | C++17 structured bindings |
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
| `Triple(a, b, c)` | ✅ | `std::make_tuple(a, b, c)` | |
| `list[i]` | ✅ | `list[i]` | C++ `std::vector` is 0-indexed — same as Kotlin |
| `map[key]` | ✅ | `map[key]` | |
| `.size` | ✅ | `.size()` method call | Kotlin `size` is a property; C++ `size()` is a method — call site compiles correctly |
| `.isEmpty()` | ✅ | `.empty()` | |
| `.isNotEmpty()` | ✅ | `!c.empty()` | |
| `.first()` | ✅ | `.front()` | |
| `.last()` | ✅ | `.back()` | |
| `.first { pred }` | ✅ | `*std::find_if(c.begin(), c.end(), pred)` | UB if not found |
| `.firstOrNull()` | ✅ | `c.empty() ? std::nullopt : std::optional{c.front()}` | |
| `.firstOrNull { pred }` | ✅ | `std::find_if` + `std::optional` wrapper | |
| `.lastOrNull()` | ✅ | `c.empty() ? std::nullopt : std::optional{c.back()}` | |
| `.lastOrNull { pred }` | ✅ | `std::find_if` with reverse iterators + `std::optional` wrapper | |
| `.forEach { }` | ✅ | `ktox::forEach(c, [&](auto& it) { … })` | |
| `.map { }` | ✅ | `ktox::map(c, [&](auto& it) { return …; })` | Returns `std::vector` |
| `.filter { }` | ✅ | `ktox::filter(c, [&](auto& it) { return …; })` | Returns same container type |
| `.any { }` | ✅ | `ktox::any(c, pred)` → `std::any_of` | |
| `.all { }` | ✅ | `ktox::all(c, pred)` → `std::all_of` | |
| `.none { }` | ✅ | `ktox::none(c, pred)` → `std::none_of` | |
| `.count()` | ✅ | `.size()` | |
| `.count { }` | ✅ | `std::count_if(c.begin(), c.end(), pred)` | |
| `.sorted()` | ✅ | `ktox::sorted(c)` | Returns sorted copy |
| `.sortedWith { cmp }` | ✅ | `ktox::sortedWith(c, comparator)` | Returns sorted copy with custom comparator |
| `.reversed()` | ✅ | `ktox::reversed(c)` | Returns reversed copy; also works for `std::string` |
| `.joinToString(sep)` | ✅ | `ktox::joinToString(c, sep)` | |
| `.contains(x)` | ✅ | `ktox::contains(c, x)` | |
| `.toList()` / `.toMutableList()` | ✅ | `std::vector(c.begin(), c.end())` | |
| `.toSet()` / `.toMutableSet()` | ✅ | `std::unordered_set(c.begin(), c.end())` | |
| `.flatMap { }` | ✅ | `ktox::flatMap(c, lambda)` | Returns flattened `std::vector` |
| `.zip(other)` | ✅ | `ktox::zip(c, other)` | Returns `std::vector<std::pair<A,B>>` |
| `.take(n)` | ✅ | `ktox::take(c, n)` | |
| `.drop(n)` | ✅ | `ktox::drop(c, n)` | |
| `.takeWhile { }` | ✅ | `ktox::take_while(c, lambda)` | |
| `.dropWhile { }` | ✅ | `ktox::drop_while(c, lambda)` | |
| `.distinct()` | ✅ | `ktox::distinct(c)` | Preserves first occurrence |
| `.sum()` | ✅ | `ktox::sum(c)` | Sums numeric elements |
| `.fold(seed) { acc, it -> }` | ✅ | `ktox::fold(c, seed, lambda)` | |
| `.reduce { acc, it -> }` | ✅ | `ktox::reduce(c, lambda)` | |
| `.forEachIndexed { index, it -> }` | ✅ | `ktox::forEachIndexed(c, lambda)` | |
| `.mapIndexed { index, it -> }` | ✅ | `ktox::mapIndexed(c, lambda)` | |
| `.filterIndexed { index, it -> }` | ✅ | `ktox::filterIndexed(c, lambda)` | |
| `.groupBy { }` | ✅ | `ktox::groupBy(c, lambda)` | Returns `std::unordered_map<K, vector<V>>` |
| `.associateBy { }` | ✅ | `ktox::associateBy(c, lambda)` | Returns `std::unordered_map<K, V>` |
| `.sortedBy { }` | ✅ | `ktox::sortedBy(c, lambda)` | Returns sorted copy by key selector |
| `.sortedByDescending { }` | ✅ | `ktox::sortedByDescending(c, lambda)` | |
| `.minByOrNull { }` | ✅ | `ktox::minByOrNull(c, lambda)` | Returns `std::optional<T>` |
| `.maxByOrNull { }` | ✅ | `ktox::maxByOrNull(c, lambda)` | Returns `std::optional<T>` |
| `.flatten()` | ✅ | `ktox::flatten(c)` | For `vector<vector<T>>` |
| `.toMap()` | ✅ | `ktox::toMap(c)` | For `vector<pair<K,V>>` |
| `.plus(other)` | ✅ | `ktox::concat(c, other)` | Concatenates two collections |
| Map `.containsKey(k)` | ✅ | `map.count(k) > 0` | |
| Map `.containsValue(v)` | ✅ | `ktox::containsValue(map, v)` | |
| Map `.getOrDefault(k, d)` | ✅ | `ktox::getOrDefault(map, k, d)` | |
| Map `.getOrElse(k) { default }` | ✅ | `ktox::getOrElse(map, k, lambda)` | |
| Map `.mapValues { }` | ✅ | `ktox::mapValues(map, lambda)` | Lambda receives value type |
| Map `.mapKeys { }` | ✅ | `ktox::mapKeys(map, lambda)` | Lambda receives key type |
| Map `.filterKeys { }` | ✅ | `ktox::filterKeys(map, lambda)` | Lambda receives key type |
| Map `.filterValues { }` | ✅ | `ktox::filterValues(map, lambda)` | Lambda receives value type |
| Map `.put(k, v)` | ✅ | `(map[k] = v)` | |
| Map `.putAll(other)` | ✅ | `map.insert(other.begin(), other.end())` | |
| Map `.keys` | ✅ | `ktox::keys(map)` | Returns `std::vector<K>` |
| Map `.values` | ✅ | `ktox::values(map)` | Returns `std::vector<V>` |
| `for ((k, v) in map)` | ✅ | `for (auto& [k, v] : map)` | C++17 structured bindings |
| `.add(x)` | ✅ | `.push_back(x)` | |
| `.remove(x)` | ✅ | `erase`+`remove` idiom | |
| `.removeAt(i)` | ✅ | `.erase(begin() + i)` | |
| `.minOrNull()` | ✅ | `std::optional{*std::min_element(...)}` | |
| `.maxOrNull()` | ✅ | `std::optional{*std::max_element(...)}` | |
| `.sumOf { }` | ✅ | `ktox::sumOf(c, lambda)` | |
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
| Single inheritance `class B : A(args)` | ✅ | `class B : public A` | Super constructor arguments are forwarded via the C++ initializer list. |
| Interface | ✅ | `class` with pure virtual (`= 0`) methods and virtual destructor | |
| Multiple interface implementation `class C : A(args), B, C` | ✅ | `class C : public A, public B, public C` | All listed supertypes appear in the C++ inheritance list. |
| `override fun` | ✅ | Method emitted with `virtual` keyword | Methods with `override` are marked `virtual` in C++. |
| `super.method()` | ✅ | `Base::method()` | Uses C++ scope-resolution syntax to call the base class implementation. |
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
| Lambda with implicit `it` | ✅ | `[&](auto& it) { … }` | Detected by body text scan; declare parameter explicitly when ambiguous: `{ it -> … }` |
| Capturing outer variables | ✅ | `[&](…)` — capture-all by reference | |
| Function type `(A) -> B` | ⚠️ | Function-type parameters emitted as-is; not mapped to `std::function<B(A)>` | |
| SAM conversion | ❌ | Not supported | |
| Trailing lambda | ✅ | Lambda argument placed last | |
| Block expression `run { }` | ✅ | `[&]() { … }()` IIFE | |
| Destructuring lambda `{ (k, v) -> }` | ❌ | Not supported | |

---

## 13. Scope Functions

The `ktox-lib.hpp` header provides C++ equivalents for Kotlin's scope functions:

| Kotlin | C++ (ktox-lib.hpp) | Status | Notes |
|--------|-------------------|--------|-------|
| `obj.let { it -> … }` | `ktox::let(obj, [&](auto& it) { return …; })` | ✅ | Returns lambda result |
| `obj.also { it -> … }` | `ktox::also(obj, [&](auto& it) { … })` | ✅ | Returns the object |
| `obj.apply { … }` | `ktox::apply(obj, [&](auto& self) { … })` | ✅ | Returns the object; `this` → `self` |
| `obj.run { … }` | `ktox::run([&]() { return …; })` | ✅ | |
| `run { … }` (standalone) | `ktox::run([&]() { return …; })` | ✅ | |
| `obj.takeIf { it -> … }` | `ktox::takeIf(obj, [&](auto& it) { return …; })` | ✅ | Returns `std::optional` |
| `obj.takeUnless { it -> … }` | `ktox::takeUnless(obj, [&](auto& it) { return …; })` | ✅ | Returns `std::optional`; `ktox::takeUnless` defined in ktox-lib.hpp |
| `with(obj) { … }` | ✅ | `ktox::with(obj, [&](auto& self) { return …; })` | `this` → `self` |
| `repeat(n) { … }` | `ktox::repeat(n, [&](int32_t __i) { … })` | ✅ | Index variable named `__i` |

!!! note
    Scope functions are **not** automatically inserted at call sites.  The transpiler emits the call exactly as written in Kotlin (`obj.also { … }`) which relies on the ktox headers providing the correct `ktox::also` template.

---

## 14. Exception Handling

| Feature | Status | C++ output | Notes |
|---------|--------|-----------|-------|
| `try { }` | ✅ | `try { }` | |
| `catch (e: ExceptionType)` | ✅ | `catch (ExceptionType& e)` | Type mapped via the standard type-mapping table |
| `catch (e: Exception)` | ✅ | `catch (std::exception& e)` | All Kotlin exception types mapped to C++ stdlib equivalents |
| Multiple `catch` blocks | ✅ | Sequential `catch` clauses | |

**Kotlin → C++ exception type mapping:**

| Kotlin Exception | C++ Exception |
|-----------------|---------------|
| `Exception` / `Throwable` | `std::exception` |
| `RuntimeException` | `std::runtime_error` |
| `IllegalArgumentException` | `std::invalid_argument` |
| `IllegalStateException` | `std::logic_error` |
| `UnsupportedOperationException` | `std::logic_error` |
| `IndexOutOfBoundsException` | `std::out_of_range` |
| `NullPointerException` | `std::runtime_error` |
| `ArithmeticException` | `std::runtime_error` |
| `NumberFormatException` | `std::invalid_argument` |
| `Error` | `std::runtime_error` |

> ⚠️ Integer division by zero is **not** a catchable C++ exception (it is undefined behavior / SIGFPE). Use explicit checks or `std::invalid_argument`.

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
    catch (std::exception& e) {
        ktox::println(e.what());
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

## 18. Destructuring

| Feature | Status | C++ output | Notes |
|---------|--------|-----------|-------|
| `val (a, b) = pair` | ❌ | Emitted as `/* unsupported: KtDestructuringDeclaration */` | **Will not compile.** Workaround: `auto [a, b] = pair;` (C++17 structured bindings) and rewrite the Kotlin with `@NativeName` or a helper. |
| `for ((k, v) in map)` | ⚠️ | `for (auto& (k, v) : map)` — not valid C++ | Use `for (auto& [k, v] : map)` (C++17). This requires a manual rewrite. |
| `val (a, b) = listOf(1, 2)` | ❌ | Unsupported | |
| `componentN()` on data class | ✅ | Auto-generated `auto componentN() const { return fieldN; }` methods | |

---

## 19. Type Checks & Casts

| Feature | Status | C++ output | Notes |
|---------|--------|-----------|-------|
| `x is T` | ⚠️ | `(dynamic_cast<T*>(&x) != nullptr)` | Requires `T` to be polymorphic (at least one virtual function). Does not work for value types, primitives, or `std::string`. |
| `x !is T` | ⚠️ | `!(dynamic_cast<T*>(&x) != nullptr)` | Same limitation |
| `x as T` | ✅ | `static_cast<T>(x)` | Unsafe — no runtime check |
| `x as? T` | ⚠️ | `dynamic_cast<T*>(&x)` | Returns a raw pointer, not `std::optional<T>` |
| Smart cast | ❌ | Not generated | After an `is` check, the variable is not narrowed. Dereference the `dynamic_cast` pointer manually. |

---

## 20. Multifile / Package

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
2. **`object` / `companion object` static fields without explicit type** — `static auto name = value;` is not valid C++. Workaround: annotate with `@NativeName` or explicitly specify the type.
3. **Lambda implicit `it`** — `it` is implicitly declared as the parameter name (`auto& it`) when no explicit parameter is given. If a parameter other than `it` is used, declare it explicitly: `{ x -> x + 1 }`.
4. **`is` type check on non-polymorphic types** — `dynamic_cast` requires a virtual function table. Ensure at least one `virtual` method exists.
5. **Named arguments** — argument names are ignored; all arguments are passed positionally. Reorder arguments to match the C++ parameter order if you used named arguments out of order in Kotlin.
6. **`sealed class` subclass enforcement** — sealed classes are emitted as abstract classes; the compiler does not enforce that all subclasses are declared in the same file.
7. **`try` as an expression** (e.g. `val x = try { … } catch { … }`) — not yet supported; emits `/* unsupported */`. Restructure to a `var` + `try` block statement.
8. **Integer division by zero** — `1 / 0` is undefined behavior in C++ and triggers SIGFPE (not a catchable exception). Use explicit bounds checks.
9. **`val` with mutable collections** — `val m = mutableMapOf<K,V>()` emits `const auto m = std::unordered_map<K,V>{}` which prevents inserting elements. Use `var` for mutable collections.
10. **`operator fun set`** — `operator fun set(k, v)` cannot be emitted as `operator[]` in C++ (subscript operator only takes one argument). The method is still callable as `obj.set(k, v)` and `obj[k] = v` subscript assignment is not supported.
11. **Generic lambdas as `std::function` arguments** — lambdas with implicit `auto&` parameters cannot always be converted to explicit `std::function<R(Args...)>` types. Use explicit parameter types (`{ x: Int -> x + 1 }`) when passing lambdas to higher-order functions typed as `std::function`.
