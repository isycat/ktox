# Kotlin-to-Lua Language Coverage

This document is the authoritative reference for what Kotlin language features are supported, partially supported, or unsupported by the ktox-lua transpiler.  Every feature that is **not** fully supported has a workaround and/or implementation note so it is never forgotten.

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
20. [Delegation](#20-delegation)
21. [Multifile / Package](#21-multifile--package)

---

## 1. Primitive Types & Literals

| Feature | Status | Lua output | Notes |
|---------|--------|-----------|-------|
| `Int`, `Long`, `Short`, `Byte` | ✅ | Lua number | All map to single Lua number type |
| `Float`, `Double` | ✅ | Lua number | No precision distinction in Lua |
| `Boolean` | ✅ | `true` / `false` | |
| `Char` | ⚠️ | Single-char string | Lua has no char type; arithmetic on Char not supported |
| `Unit` | ✅ | `nil` / no value | Void functions omit return |
| `Nothing` | ⚠️ | Lua error | `throw` and `TODO()` produce `error(...)` |
| Binary literal `0b1010` | ✅ | `10` (decimal) | Converted at compile time |
| Long suffix `42L` | ✅ | `42` | Suffix stripped |
| Float suffix `3.14f` | ✅ | `3.14` | Suffix stripped |
| Hex literal `0xFF` | ✅ | `0xff` | Passed through unchanged (Lua 5.2+ supports hex) |
| Underscore separators `1_000_000` | ⚠️ | `1000000` | Stripped at compile time |

---

## 2. Strings

| Feature | Status | Lua output | Notes |
|---------|--------|-----------|-------|
| String literals | ✅ | `"..."` | |
| String templates `"$x"` | ✅ | `tostring(x)` interpolation | |
| String templates `"${expr}"` | ✅ | `tostring(expr)` interpolation | |
| `+` concatenation | ✅ | `..` | |
| `length` / `count()` | ✅ | `#s` | |
| `uppercase()` / `lowercase()` | ✅ | `ktox_uppercase(s)` / `ktox_lowercase(s)` | |
| `trim()` / `trimStart()` / `trimEnd()` | ✅ | `ktox_trim(s)` etc. | |
| `split(delimiter)` | ✅ | `ktox_split(s, delim)` | |
| `indexOf(str)` | ✅ | `ktox_indexOf(s, sub)` | |
| `startsWith(prefix)` | ✅ | `ktox_startsWith(s, p)` | |
| `endsWith(suffix)` | ✅ | `ktox_endsWith(s, p)` | |
| `replace(old, new)` | ✅ | `ktox_replace(s, old, new)` | |
| `replace(Regex, ...)` | ✅ | `ktox_replaceRegex(s, ...)` | |
| `contains(str)` | ✅ | `ktox_contains(s, sub)` | |
| `lines()` | ✅ | `ktox_lines(s)` | |
| `repeat(n)` | ✅ | `ktox_repeat(s, n)` | |
| `padStart` / `padEnd` | ✅ | `ktox_padStart` / `ktox_padEnd` | |
| `removePrefix` / `removeSuffix` | ✅ | `ktox_removePrefix` / `ktox_removeSuffix` | |
| `toInt()` / `toDouble()` | ✅ | `tonumber(s)` | |
| `isBlank()` / `isEmpty()` | ✅ | `ktox_isBlank(s)` / `#s == 0` | |
| `format()` | ✅ | `ktox_format(...)` | |
| `matches(Regex)` | ✅ | `ktox_matches(s, pattern)` | |
| Raw strings `"""..."""` | ⚠️ | Lua string with escaped newlines | Whitespace trimming approximated |
| `substring(from, to)` | ✅ | `ktox_substring(s, from, to)` | |
| `reversed()` | ✅ | `ktox_reversed(s)` | |
| Char iteration `for (c in str)` | ✅ | `for c in s:gmatch(".")` | |

---

## 3. Variables & Properties

| Feature | Status | Lua output | Notes |
|---------|--------|-----------|-------|
| `val` (immutable local) | ✅ | `local x = ...` | Lua has no enforced immutability |
| `var` (mutable local) | ✅ | `local x = ...` | |
| Top-level `val` / `var` | ✅ | Global variable | |
| Late-init `var` | ⚠️ | `nil` initialized | No runtime `UninitializedPropertyAccessException` |
| Computed property `get()` | ✅ | Method `Class:propName()` | |
| Backing field `field` | ❌ | Not supported | Use explicit field name inside class body |
| Delegated property `by lazy` | ❌ | Not supported | Workaround: explicit one-time init with `nil` check |
| Delegated property `by Delegates.*` | ❌ | Not supported | |
| Property `@ReplaceReferencesWithLiteral` | ✅ | Inlined literal | ktox annotation for constant folding |

---

## 4. Operators

### Arithmetic & Comparison

| Feature | Status | Lua output |
|---------|--------|-----------|
| `+`, `-`, `*`, `/`, `%` | ✅ | `+`, `-`, `*`, `/`, `%` |
| `==`, `!=` | ✅ | `==`, `~=` |
| `<`, `>`, `<=`, `>=` | ✅ | Direct Lua operators |
| `&&`, `\|\|`, `!` | ✅ | `and`, `or`, `not` |
| `..` range | ✅ | `{lo, hi}` table |
| `..<` until | ✅ | `ktox_rangeUntil(lo, hi)` |
| `downTo` | ✅ | For-loop step detection |
| `step` | ✅ | For-loop step |
| Elvis `?:` | ✅ | `(x ~= nil and x or default)` |

### Bitwise (Stdlib Infix)

| Feature | Status | Lua output |
|---------|--------|-----------|
| `and` (bitwise Int) | ✅ | `a & b` |
| `or` (bitwise Int) | ✅ | `a \| b` |
| `xor` | ✅ | `a ~ b` |
| `shl` | ✅ | `a << b` |
| `shr` / `ushr` | ✅ | `a >> b` |

### Operator Overloads

| Feature | Status | Lua output | Notes |
|---------|--------|-----------|-------|
| `operator fun plus/minus/times/div/rem` | ✅ | `+`, `-`, `*`, `/`, `%` | Via `__add/__sub/__mul/__div/__mod` metamethods |
| `operator fun unaryPlus/unaryMinus` | ✅ | `a:unaryPlus()` / `a:unaryMinus()` | |
| `operator fun not` | ✅ | `a:not()` | |
| `operator fun inc/dec` | ✅ | `a = a:inc()` / `a = a:dec()` | |
| `operator fun get/set` | ✅ | `a:get(key)` / `a:set(key, val)` | |
| `operator fun invoke` | ✅ | `a:invoke(...)` | |
| `operator fun compareTo` | ⚠️ | `a:compareTo(b)` | Comparison operators NOT wired automatically to compareTo |
| `operator fun contains` | ✅ | `a:contains(x)` | `in` / `!in` |
| `operator fun rangeTo/rangeUntil` | ✅ | `a:rangeTo(b)` / `a:rangeUntil(b)` | |
| `operator fun iterator` | ✅ | `for x in a:iterator() do` | |
| `operator fun plusAssign/minusAssign/...` | ✅ | `a:plusAssign(b)` | When defined on receiver type |

### User-Defined Infix Functions

| Feature | Status | Lua output | Notes |
|---------|--------|-----------|-------|
| `infix fun` member method | ✅ | `a:methodName(b)` | Colon dispatch |
| `infix fun` top-level extension | ✅ | `prefix_methodName(a, b)` | prefix from receiver type |
| `infix fun` free top-level function | ✅ | `methodName(a, b)` | Plain function call |

---

## 5. Control Flow

| Feature | Status | Lua output | Notes |
|---------|--------|-----------|-------|
| `if` / `else if` / `else` | ✅ | `if … then … elseif … end` | |
| `if` as expression | ✅ | Ternary or block with return | |
| `when` (switch) | ✅ | `if … elseif … end` chain | |
| `when` with subject | ✅ | Subject stored in local; conditions compared | |
| `when` is-check | ✅ | `type(x) == "T"` or `ktox_isinstance(x, C)` | |
| `when` range check | ✅ | `(x >= lo and x <= hi)` | |
| `for (i in a..b)` | ✅ | `for i = a, b do` | |
| `for (i in a until b)` | ✅ | `for i = a, b-1 do` | |
| `for (i in a downTo b)` | ✅ | `for i = a, b, -1 do` | |
| `for (i in a..b step n)` | ✅ | `for i = a, b, n do` | |
| `for (x in collection)` | ✅ | `for x in ktox_ipairs(col) do` | |
| `for ((k, v) in map)` | ✅ | `for k, v in pairs(map) do` | |
| `while` | ✅ | `while … do` | |
| `do…while` | ✅ | `repeat … until not (cond)` | |
| `break` | ✅ | `break` | |
| `continue` | ✅ | `goto continue` + `::continue::` label | Lua 5.2+ required |
| `return` | ✅ | `return` | |
| Labeled `break@label` | ❌ | Not supported | Workaround: restructure with boolean flags |
| Labeled `continue@label` | ❌ | Not supported | Only innermost loop is targeted |
| Labeled `return@label` | ❌ | Not supported | Only relevant for lambdas |

---

## 6. Functions

| Feature | Status | Lua output | Notes |
|---------|--------|-----------|-------|
| Top-level function | ✅ | `function name(params) … end` | |
| Member function | ✅ | `function Class:name(params) … end` | |
| Static/companion function | ✅ | `function Class.name(params) … end` | Dot syntax |
| Extension function (primitive receiver) | ✅ | `function type_name(self, params) … end` | |
| Extension function (class receiver) | ✅ | `function ClassName:name(params) … end` | Colon dispatch |
| Default parameter values | ⚠️ | Not emitted | Values replaced with `nil`; caller must supply all args. Workaround: add nil-check at the top of the function body. |
| Named arguments | ⚠️ | Ignored | Arguments are positional in Lua. Workaround: use a table parameter. |
| Varargs `vararg` | ⚠️ | `...` unpacked | Basic vararg support; `args.size` etc. not available |
| `infix fun` member | ✅ | `a:methodName(b)` | See [Operator Overloads](#user-defined-infix-functions) |
| `inline fun` | ⚠️ | Treated as regular function | Inlining does not happen at Lua level |
| `tailrec fun` | ⚠️ | Emitted as regular recursion | No Lua tail-call optimization guarantee |
| `suspend fun` | ❌ | Not supported | Coroutines are unsupported; see section 15 |
| `operator fun` | ✅ | See operator overloads section | |
| `fun main()` | ✅ | `local function main() … end; main()` | Entry point special case |
| `fun defaultScript()` | ✅ | Body emitted as top-level statements | DotA2 / Lua module entry point |

---

## 7. Null Safety

| Feature | Status | Lua output | Notes |
|---------|--------|-----------|-------|
| Nullable type `T?` | ✅ | `nil`-able Lua value | No type enforcement at Lua level |
| Non-null assertion `x!!` | ✅ | `x` (asserted) | No runtime check emitted; use Lua assertions if needed |
| Safe call `x?.y` | ✅ | `(x ~= nil) and x.y or nil` | |
| Safe call chain `a?.b?.c` | ✅ | `do … end` block with `__tN` locals | Flattened to avoid repeated nil checks |
| Elvis `?:` | ✅ | `(x ~= nil and x or default)` | |
| `let` with null safety | ✅ | `if x ~= nil then ktox_let(x, …) end` | |
| Safe cast `as?` | ✅ | `nil` if not castable | Uses `type()` or `ktox_isinstance` |

---

## 8. Collections

| Feature | Status | Lua output | Notes |
|---------|--------|-----------|-------|
| `listOf(...)` / `mutableListOf(...)` | ✅ | `{...}` table | |
| `mapOf(...)` / `mutableMapOf(...)` | ✅ | `{[k]=v, ...}` table | |
| `setOf(...)` / `mutableSetOf(...)` | ⚠️ | `{v1, v2, ...}` (list) | Set semantics not enforced |
| `emptyList()` / `emptyMap()` | ✅ | `{}` | |
| `list.size` | ✅ | `#list` | |
| `map.keys` | ✅ | `ktox_keys(map)` | |
| `map.values` | ✅ | `ktox_values(map)` | |
| `map.entries` | ✅ | `ktox_entries(map)` | |
| `list[i]` | ✅ | `list[i+1]` | Lua is 1-indexed |
| `list.add(x)` | ✅ | `ktox_add(list, x)` | |
| `list.removeAt(i)` | ✅ | `ktox_removeAt(list, i+1)` | |
| `list.forEach` / `map` / `filter` / etc. | ✅ | `ktox_forEach(...)` etc. | Full iterable function support |
| `list + list2` | ✅ | `ktox_plus(list, list2)` | |
| `map + map2` | ✅ | `ktox_mapPlus(map, map2)` | |
| `Pair(a, b)` | ✅ | `{a, b}` | |
| `pair.first` / `pair.second` | ✅ | `pair[1]` / `pair[2]` | |
| `Triple(a, b, c)` | ⚠️ | `{a, b, c}` | `third` not auto-mapped; use `[3]` |
| Array `arrayOf(...)` | ✅ | `{...}` table | |
| `IntArray`, `DoubleArray`, etc. | ✅ | `{...}` table | |

---

## 9. Classes & Objects

| Feature | Status | Lua output | Notes |
|---------|--------|-----------|-------|
| `class` with constructor params | ✅ | `Class:new(...)` + `self.field = ...` | |
| `class` with body methods | ✅ | `function Class:method(...)` | |
| `data class` | ✅ | Adds `equals`, `toString`, `copy`, `componentN` | |
| `open class` | ✅ | No Lua difference; inheritance via `setmetatable` | |
| `abstract class` | ⚠️ | No abstract enforcement | Abstract methods emit empty stubs |
| `sealed class` | ⚠️ | Subclasses registered but no exhaustiveness check | |
| `enum class` | ⚠️ | Global table with string values | `ordinal` and `values()` partially supported |
| `object` declaration (singleton) | ✅ | Global table + metatable, instantiated once | |
| `companion object` | ✅ | Static members emitted into the class table (dot syntax) | |
| `inner class` | ❌ | Not supported | Workaround: pass outer reference as constructor argument |
| `value class` / `inline class` | ❌ | Not supported | Workaround: use plain class with single field |
| Primary constructor body (`init {}`) | ✅ | Code inside `Class:new(...)` | |
| Secondary constructors | ❌ | Not supported | Workaround: use factory functions |
| `@LuaClass` / `@NativeName` annotations | ✅ | Remap class/function names | ktox-specific annotation support |
| `@Dota2Class` | ✅ | Engine-managed construction (no `:new()`) | For DotA2 Lua environment |

---

## 10. Inheritance & Interfaces

| Feature | Status | Lua output | Notes |
|---------|--------|-----------|-------|
| Class inheritance `class B : A(args)` | ✅ | `B = setmetatable({}, {__index = A})` | |
| Interface implementation | ⚠️ | Interface body only; no enforcement | Duck typing via Lua metatables |
| `super.method()` call | ✅ | `A.method(self, ...)` | Direct parent table dispatch |
| `override fun` | ✅ | Method emitted on subclass table | Overrides parent via metatable chain |
| `is` check (primitive type) | ✅ | `type(x) == "typename"` | |
| `is` check (user-defined class) | ✅ | `ktox_isinstance(x, Class)` | Walks metatable chain; supports inheritance |
| `!is` check | ✅ | `not (...)` wrapping | |
| `as` cast | ⚠️ | No-op; returns the same value | No runtime type check or conversion |
| `as?` safe cast | ✅ | Returns `nil` if type mismatch | |

---

## 11. Generics

| Feature | Status | Lua output | Notes |
|---------|--------|-----------|-------|
| Generic type parameters `T` | ✅ | Erased (not emitted) | Lua is dynamically typed |
| Generic function calls | ✅ | Type args stripped | |
| Reified type parameters | ❌ | Not supported | Workaround: pass the class/type as a parameter |
| Bounded type parameters `<T : Comparable<T>>` | ⚠️ | Bound ignored at Lua level | |

---

## 12. Lambdas & Higher-Order Functions

| Feature | Status | Lua output | Notes |
|---------|--------|-----------|-------|
| Lambda `{ x -> x * 2 }` | ✅ | `function(x) return x * 2 end` | |
| Lambda with implicit `it` | ✅ | `function(it) … end` | |
| Capturing outer variables | ✅ | Lua upvalues | |
| Function type `(A, B) -> C` | ✅ | `function(a, b) return c end` | |
| SAM conversion | ⚠️ | Lambda passed directly | Interfaces not enforced |
| Destructuring lambda `{ (k, v) -> }` | ✅ | `function(k, v) …` (unpacked) | For map/entry iteration |
| `forEach` / `map` / `filter` etc. | ✅ | `ktox_forEach(...)` etc. | Full higher-order function support |

---

## 13. Scope Functions

| Feature | Status | Lua output | Notes |
|---------|--------|-----------|-------|
| `let { it -> }` | ✅ | `ktox_let(obj, function(it) … end)` | |
| `also { it -> }` | ✅ | `ktox_also(obj, function(it) … end)` | |
| `apply { }` | ✅ | `ktox_apply(obj, function(self) … end)` | `this` → `self` |
| `run { }` (no receiver) | ✅ | `(function() … end)()` | IIFE |
| `x.run { }` (receiver) | ✅ | `(function(self) … end)(x)` | |
| `x?.run { }` | ✅ | `x ~= nil and (function(self)…end)(x) or nil` | |
| `with(obj) { }` | ✅ | `(function(self) … end)(obj)` | |
| `takeIf { }` | ✅ | `ktox_takeIf(obj, function(it) … end)` | |
| `takeUnless { }` | ⚠️ | Not yet mapped | Workaround: `takeIf { !it.condition }` |

---

## 14. Exception Handling

| Feature | Status | Lua output | Notes |
|---------|--------|-----------|-------|
| `try { } catch(e: T) { }` | ✅ | `pcall(function() … end)` pattern | |
| `finally { }` | ✅ | Emitted after pcall block | |
| `throw Exception(...)` | ✅ | `error(...)` | |
| Multiple `catch` blocks | ✅ | Chained `if type(e) == … end` | |
| `return` inside `try` | ⚠️ | Returns from pcall lambda only | **Known limitation**: `return x` inside `try` only exits the pcall lambda, not the enclosing function. Workaround: assign to an outer local and return it after the pcall block. |
| Custom exception classes | ✅ | Regular class; `error(obj)` | |

---

## 15. Coroutines

| Feature | Status | Notes |
|---------|--------|-------|
| `suspend fun` | ❌ | Not supported |
| `async { }` / `await()` | ❌ | Not supported |
| `Flow` / `Channel` | ❌ | Not supported |
| `launch` / `runBlocking` | ❌ | Not supported |
| Lua coroutines | ❌ | No automatic mapping from Kotlin coroutines |

**Workaround**: If coroutine-style concurrency is needed, restructure code as callbacks or use Lua's native `coroutine` library directly with `@NativeName`-annotated functions.

---

## 16. Standard Library

### kotlin.math

| Feature | Status | Notes |
|---------|--------|-------|
| `abs`, `sqrt`, `pow`, `floor`, `ceil`, `round` etc. | ✅ | Mapped to `ktox_math.*` |

### kotlin.random

| Feature | Status | Notes |
|---------|--------|-------|
| `Random.nextInt()`, `Random.nextDouble()` etc. | ✅ | Mapped to `ktox_random.*` |

### kotlin.uuid

| Feature | Status | Notes |
|---------|--------|-------|
| `Uuid.random()` | ✅ | Mapped to `ktox_uuid.*` |

### kotlin.time

| Feature | Status | Notes |
|---------|--------|-------|
| `Duration`, `TimeSource` etc. | ✅ | Mapped to `ktox_time.*` |

### kotlinx.datetime

| Feature | Status | Notes |
|---------|--------|-------|
| `LocalDate`, `LocalDateTime`, `LocalTime` | ✅ | Mapped to `ktox_datetime.*` |
| `DatePeriod`, `DateTimePeriod` | ✅ | Mapped to `ktox_datetime.*` |
| Property accessors (`.year`, `.month`, etc.) | ✅ | Mapped to Lua method calls |

---

## 17. Annotations

| Feature | Status | Notes |
|---------|--------|-------|
| `@NativeName("luaName")` | ✅ | Overrides emitted function/class/property name |
| `@ReplaceReferencesWithLiteral` | ✅ | Inlines a literal string value wherever this symbol is referenced |
| `@Dota2Class` | ✅ | Marks class for engine-managed construction (no `:new()`) |
| `@LuaClass` | ✅ | Marks class for Lua-specific treatment |
| `@Suppress` | ✅ | Passed through (no-op at Lua level) |
| JVM annotations (`@JvmStatic`, etc.) | ⚠️ | Ignored | No JVM runtime |
| `@Serializable` | ❌ | Not supported |
---

## 18. Destructuring

| Feature | Status | Lua output | Notes |
|---------|--------|-----------|-------|
| `val (a, b) = pair` | ✅ | `local __ktox_d = pair; local a = __ktox_d[1]; …` | Uses 1-indexed Lua array access |
| `val (a, b) = listOf(1, 2)` | ✅ | Same as above | |
| `for ((k, v) in map)` | ✅ | `for k, v in pairs(map)` | |
| `for ((a, b) in listOfPairs)` | ✅ | `for a, b in ktox_destructuredPairs(…)` | |
| Ignoring components `val (_, b) = pair` | ✅ | `local _ = …; local b = …` | |
| `componentN()` functions | ✅ | Auto-generated for `data class` | |
| Custom `componentN()` | ✅ | User-defined `componentN` methods | |

---

## 19. Type Checks & Casts

| Feature | Status | Lua output | Notes |
|---------|--------|-----------|-------|
| `x is String` | ✅ | `type(x) == "string"` | |
| `x is Int` / `x is Number` | ✅ | `type(x) == "number"` | |
| `x is Boolean` | ✅ | `type(x) == "boolean"` | |
| `x is UserClass` | ✅ | `ktox_isinstance(x, UserClass)` | Walks metatable chain; supports inheritance |
| `x !is T` | ✅ | `not (type(x) == "T")` or `not (ktox_isinstance(x, C))` | |
| Smart cast | ⚠️ | No-op | Lua is dynamically typed; no additional check generated |
| `x as T` | ⚠️ | No-op | No runtime check; trust the type declaration |
| `x as? T` | ✅ | Returns `nil` if not an instance of T | |

---

## 20. Delegation

| Feature | Status | Notes |
|---------|--------|-------|
| Property delegation `by lazy { }` | ❌ | Not supported. Workaround: explicit `nil` check and one-time init. |
| Property delegation `by Delegates.observable` | ❌ | Not supported |
| Class delegation `class A : B by impl` | ❌ | Not supported. Workaround: explicit forwarding methods. |

---

## 21. Multifile / Package

| Feature | Status | Notes |
|---------|--------|-------|
| `package` declaration | ✅ | Used for `require()` path resolution |
| `import` declarations | ✅ | Used to detect stdlib mappings and requires |
| `require(...)` (Lua) | ✅ | Pass-through via `@NativeName` or `@ReplaceReferencesWithLiteral` |
| Multiple files in same package | ✅ | Each file is a separate Lua module |
| `internal` visibility | ⚠️ | Ignored; all symbols are global in Lua |
| `private` to file | ⚠️ | Not enforced at Lua level |

---

## Summary of Known Limitations

1. **`return` inside `try`**: Only exits the pcall lambda. Use an outer local variable to pass the return value out.
2. **Default parameter values**: Not emitted. All callers must supply all arguments, or use nil-checks in the body.
3. **Named arguments**: Ignored at transpilation. All arguments are positional.
4. **Labeled break/continue**: Only the innermost loop is targeted by `break`/`continue`.
5. **Coroutines**: Entirely unsupported. Refactor to callbacks.
6. **`lazy` / `Delegates`**: Not supported. Use manual lazy-init pattern.
7. **Inner classes**: Not supported. Pass the outer reference explicitly.
8. **`compareTo` operator**: Not automatically wired to `<`, `>`, `<=`, `>=` for user types.
9. **Secondary constructors**: Not supported. Use factory functions.
10. **`value class` / `inline class`**: Not supported.
11. **`sealed class` exhaustiveness**: Not checked at Lua level.
12. **Implicit `self.` prefix in method bodies**: Class property accesses inside member functions are emitted without the `self.` prefix (e.g., `return x * other.x` instead of `return self.x * other.x`). This works for simple cases where local variables do not shadow class properties, but may produce incorrect code when property names conflict with parameter or local variable names. Workaround: access the backing field explicitly or avoid parameter names that shadow class properties.
