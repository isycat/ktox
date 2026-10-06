# Known limitations

A transpiler's contract is: **produce correct output, or fail loudly.** Silently emitting
plausible-but-wrong code is the one unacceptable outcome. The cases below are where ktox does not
yet meet that contract. They are grouped by how they surface today.

Legend:

- 🔴 **Silent miscompilation** — ktox emits output that transpiles and passes the output check
  (`checkLuaOutput` load / `checkJsOutput` V8 parse / `checkCppOutput` `-fsyntax-only`) but is
  wrong at runtime. These are the priority gaps: a user gets no signal.
- 🟠 **Invalid output** — ktox emits target code that does not load/compile. The *output check*
  catches it (a clear error), but the transpiler itself does not reject the input up front.
- 🟢 **Rejected** — ktox throws `KtoxUnsupportedException` with a clickable location. Working as
  intended; listed so the boundary is explicit.

Two entries come first and are none of those three, because they are not gaps in ktox: they are the
places where a target language's own representation cannot hold what Kotlin means. A workaround is
possible for each — a value that stands for the thing the target cannot store — and only one of them
has one today.

---

## ⬛ The target's own limits

### A lua table cannot hold a nil — worked around, visible at the boundary

In lua a table slot holding `nil` is not a slot holding nothing — it is **absent**. `#` on a table
with a hole in it is undefined, `pairs` never yields the key, `next` skips it and `table.insert`
puts the next value in its place. There is no value that is both `nil` and occupies a slot, so
there is nothing a `List<T?>`, an `Array<T?>` or a `Map<K, V?>` could put there.

#### What ktox does about it

A null element inside a ktox-owned collection is **`ktox_null`**, one sentinel value shared by every
collection, put into a slot by `ktox_box` and taken out of one by `ktox_unbox`. Core says which
containers need it — the static type of the container, not of the read — and the runtime opens a
slot for every element it hands a lambda or answers, and closes one around every value it stores.

**Inside transpiled Kotlin this is complete and invisible.** Length, iteration, indexing, insertion,
removal, equality, printing, sorting, grouping and the rest of the collection surface all answer
what the same Kotlin answers in a JVM (`LuaNullElementTest` executes them; `Js`/`CppNullElementTest`
run the same shapes on the targets that hold a real null). A Kotlin author writes `null` and reads
`null`, and never sees the sentinel. If ktox ever hands one out, that is a bug in ktox, not this
limitation.

#### What is left, and it is only the boundary

The sentinel is **ktox's own**. Nothing outside the emitted program knows what it is.

1. **A collection with a null in it, handed to something ktox does not emit** — an engine API, the
   wire (`CustomGameEventManager`), a Valve script, any hand-written lua — carries the sentinel
   **table** where Kotlin meant null. The receiver sees a table, not a missing value.
   - *Workaround:* do not put nulls in a collection that crosses that boundary; map them to
     something the receiver understands (a sentinel of its own, an empty string, `-1`) before
     handing it over.

2. **A table ktox RECEIVES from the engine has real absent slots**, so a `List<T?>` or `Map<K, V?>`
   typed over engine data still has lua's undefined `#`: `size` can be wrong, and iteration can stop
   early. ktox reads an absent slot as `null`, which is right; what it cannot know is how long the
   engine meant the table to be.
   - *Workaround:* read engine data by key, or by a count the engine itself gives you, rather than
     by `size` over a table that may have holes.

Neither case is detectable at run time — a table the engine built and a table ktox built look
exactly alike — so **the transpiler warns at each of them**, at the line, in a normal build and under
`dev` alike: a cast that says a table holds nulls (`params as Map<String, Float?>`), a
`filterNotNull`/`filterNotNullTo`/`requireNoNulls` over a table that came in through such a cast or
a native call, and a collection that can hold a null handed to a native call. A cast that is
deliberate — the table is ktox's own — is accepted with `@Suppress("UNCHECKED_CAST")`, the same way
an opaque `as?` is.

- **Backend:** Lua only. A JS array and a JS `Map` hold a real `null`; C++ holds an empty
  `std::optional` or an empty handle. Neither needs a sentinel, neither has this boundary, and
  neither warns.

### 🔴 A lua or panorama number is a double — a `Long` past 2⁵³ is a different number

```kotlin
val big = 9007199254740993L   // lua and panorama: 9007199254740992
```

Lua 5.1 and panorama's JS have exactly one numeric type, an IEEE double, whose mantissa is 53 bits.
Kotlin's `Long` is 64. Every `Long` up to 2⁵³ is exact and every one past it is rounded — the
LITERAL above is already a different number before any arithmetic touches it, and nothing throws.

Unlike the nil case there is **no workaround in place**: a `Long` is emitted as the target's own
number. One is possible — a boxed pair of 32-bit halves with arithmetic through helpers, which is
what a lua 64-bit integer library is — and it is not built, so this is a silent wrong answer today
rather than a represented value. `Long.MAX_VALUE` and `Long.MIN_VALUE` are refused loudly (they
cannot be written at all); the quiet middle is what this entry is about.

- **Backends:** Lua and JS/panorama. C++ has a real `int64_t` and is exact.
- **Workaround:** keep values that must be exact inside 2⁵³ (≈ 9.0 × 10¹⁵), or carry them as
  strings. A Kotlin `Int` is always exact in a double; only `Long` overflows the mantissa.
- **Not the same thing** as `Int` arithmetic, which wraps at 32 bits as Kotlin's does on every
  backend (a sum is wrapped, a product is multiplied in halves so a double never rounds it first).

---

### 🔴 A lua or panorama number is a double — `is Int` / `is Long` on an `Any`, and a whole `Double`'s hash

```kotlin
fun classify(x: Any) = if (x is Int) "int" else "other"
classify(2.0)        // JVM: "other"; lua and panorama: "int"
2.0.hashCode()       // JVM: 1073741824; lua and panorama: 2
(-1L).hashCode()     // JVM: 0; lua and panorama: -1, the Int's
listOf<Any>(2.0)     // JVM prints [2.0]; lua and panorama print [2]
```

The same one-number-type fact as the `Long` entry above, seen from the type checks: a whole-number
`Double`, a `Long` and an `Int` are the same value in lua and panorama, so `is Int` / `is Long` / `is Double` on
an `Any` holding one cannot tell them apart (a fractional Double is still recognised) - nor can `as? Int`,
`filterIsInstance<Int>()` or a reified `T` given `Int` - and `hashCode()` on a
whole-number Double answers the Int's hash (a fractional Double hashes exactly as Kotlin's, from its
IEEE bits), and so does a negative Long within the Int range. A whole-number Double the STATIC type names
prints `2.0` as Kotlin prints it (a `Double` local, a `List<Double>`, a `Map<String, Double>`'s values);
one held by an `Any` or a `Number` prints as the Int it is there.

- **Backends:** Lua and JS/panorama. C++ has distinct numeric types and hashes them exactly, and an `Any` or a
  `Number` there keeps the kind of number it holds.
- **Workaround:** keep a number typed as `Int`/`Double` where the distinction matters; do not key a map by a
  whole-number Double's hash across targets.

---

### A lua or panorama Char is a one-character String — as an `Any` the two are one

```kotlin
fun kind(v: Any) = if (v is Char) "char" else "other"
kind('a')            // "char" everywhere
kind("a")            // JVM: "other"; lua and panorama: "char"
kind("ab")           // "other" everywhere
```

A `Char` is the one-character string it is in lua and in panorama, so an `Any` holding a String of exactly one
character answers `is Char` as a Char does (and `is CharSequence` answers true for a Char). A String of any other
length, a number or a collection is told apart.

- **Backends:** Lua and JS/panorama. C++ has a distinct `Char` type.
- **Workaround:** keep a value that may be a Char or a one-character String typed where the distinction matters.

---

### 🔴 A lua String is UTF-8 bytes — text outside ASCII counts its bytes

```kotlin
val word = "été"
word.length          // JVM: 3; lua: 5
word.reversed()      // JVM: "été"; lua: the bytes reversed, which no font draws
"héllo".hashCode()   // JVM: over UTF-16 units; lua: over the string's bytes
```

A lua String is what the engine hands over and takes back: UTF-8 bytes, kept as they are, so a String crosses
the engine, a net table or an event unchanged, and every ASCII string answers exactly as Kotlin's. Text outside
ASCII does not: its length, its characters (`s[i]`, `first()`, `toCharArray()`), a substring, `take`, padding,
`indexOf`, `reversed` and `hashCode` count bytes where Kotlin counts UTF-16 units, so a character outside ASCII is
two or three of them, and an operation that cuts between them leaves bytes that are no character. Concatenation,
equality and printing are right whatever the text.

- **Backends:** Lua, and C++, whose `std::string` holds UTF-8 bytes too and does not yet compile a Char outside
  ASCII. Panorama's strings are UTF-16 and answer as Kotlin's (`nonascii/ATextOutsideAsciiCountsInUtf16Units`).
- **Workaround:** measure, cut and index text that may hold a player's name or localized words in panorama; in lua
  pass it through, compare it and concatenate it.

---

### A lua Set is an array — one that came over the wire is a list to an `Any`

```kotlin
fun kind(x: Any) = when (x) { is Set<*> -> "set"; is List<*> -> "list"; else -> "other" }
kind(listOf(1))            // "list" everywhere
kind(setOf(1))             // "set" everywhere
kind(arrayFromANetTable)   // lua: "list", whatever the sender held
```

A lua `Set` is the same array a `List` is (its elements kept distinct, in insertion order). The runtime
remembers which arrays are sets - every call, operator and read that answers a `Set` marks what it
answers, beside the array and not in it - so a set held as `Any`, as a `Collection` or as a
`MutableCollection` is still a set: `is Set<*>`, `==`, `hashCode()` and `add` answer as Kotlin's. The
array itself carries nothing, and crosses the wire as it always did; what arrives on the other side is
an array nothing marked. Typed as a `Set`, it is read as one. Held as `Any`, it is a list.

- **Backends:** Lua. JS/panorama's sets are `Set`s and C++'s are their own type.
- **Workaround:** give a value that comes from the engine its type where it enters the program
  (`val picked: Set<Int> = payload.picked.toSet()`), before anything holds it as `Any`.

---

### 🔴 A lua or panorama enum entry is the value that crosses the wire — as an `Any` it prints and orders as that value

```kotlin
enum class Suit(val symbol: String) { HEARTS("z"), SPADES("a") }

fun show(value: Any) = "<$value>"
show(Suit.HEARTS)                     // JVM: "<HEARTS>"; lua and panorama: "<z>"
fun <T : Comparable<T>> larger(a: T, b: T) = if (a > b) a else b
larger(Suit.HEARTS, Suit.SPADES)      // JVM: SPADES (by ordinal); lua and panorama: HEARTS ("z" > "a")
```

An entry is a bare value at runtime: its first constructor argument as written, else its name (and its
name for every entry where two entries write the same first argument). That is what lets an entry cross
a net table or an event and compare equal on the other side. Everything typed as the enum, or as a
supertype the enum implements, behaves as Kotlin's: its name, its ordinal, its properties and state,
its members and its entries' bodies, `is` / `as?` / `when`, `compareTo`, string templates. Only a value
whose static type says nothing of the enum (`Any`, an unbounded or `Comparable` type parameter) is read
as the value it is. An enum with no constructor argument prints as its name there too.

- **Backends:** Lua and JS/panorama. C++'s entries are enumerators.
- **Workaround:** keep the value typed as the enum where it is printed or ordered (`entry.name`,
  `compareBy<Suit> { it.ordinal }`), or pass `entry.name` to the code that takes an `Any`.

---

### Regex: three engines, one syntax's common part

Kotlin's `Regex` is a runtime object in every target: lua runs a backtracking engine of ktox-lib's own
(lua's patterns are not regex), panorama wraps `RegExp`, C++ wraps `std::regex` (ECMAScript). All three
read the everyday syntax - escapes, `.`, classes with `\d \w \s` inside, `\b`, `^` and `$`,
capturing, non-capturing and named groups, backreferences, alternation, greedy and lazy quantifiers -
and the options IGNORE_CASE, MULTILINE and LITERAL. The edges:

- **lua** has no lookahead / lookbehind, possessive quantifiers, Unicode classes (`\p{L}`) or
  atomic groups; `\w` and `\d` are ASCII.
- **C++** (`std::regex`) has no named groups (`(?<name>…)`, `${name}` in a replacement) and no
  DOT_MATCHES_ALL; a `Throwable` cause is kept as a copy of the base, so `e.cause` answers its
  message and string form but not its subtype.
- Any other `RegexOption` (COMMENTS, UNIX_LINES, CANON_EQ) is refused at transpile time.

### 🔴 A C++ closure that outlives its frame holds its own copies

A lambda a C++ function *answers* — the value of a `return`, or an expression body — captures by value
(`[=] mutable`), because the frame it was written in is gone by the time it runs; a lambda passed along
captures by reference, and shares the enclosing locals as Kotlin's does.

```kotlin
fun counter(): () -> Int {
    var n = 0
    return { n++ }
}
```

The closure counts in its own copy of `n`, which answers the same values as Kotlin's closure would — until
two closures are meant to share one variable (`val inc = { n++ }; val get = { n }` returned as a pair), or
the enclosing function reads `n` after handing the closure out. lua and panorama share the variable, as
Kotlin does.

## 🔴 Silent miscompilation

### `as?` on an extern class the runtime has no class for — a pass-through that never yields null

```kotlin
val spawned = event as? ServerSpawn   // a data class: an event's payload, a plain record
```

A check against a class the runtime defines asks the runtime: a library class whose class-level `@NativeName` names it
(dota-lua-types' `BaseNPC` is the engine's `CDOTA_BaseNPC`) is checked against the runtime's class of that name, the
way the runtime tells its own instances apart (dota's `HasBaseClass` walks an instance's `__index` chain to the class
table). `entIndexToHScript(index) as? BaseNPC` is null for a tree, and `unit is BaseNPC` true for a hero.

An extern class with no such runtime class - an event's payload (a data class, whose values are plain records ktox
builds as literals), a classpath type with no `@NativeName` and no transpiled artifact, or any class in a sandbox that
does not define the engine's - has nothing a check could ask:
`as?` lowers to a type-only pass-through and **always "succeeds"**, and `is` answers false. The mismatch only
surfaces when a type-specific member is called on the mis-typed value - a runtime error at the call site. Inside a
host callback that treats a script error as a veto the failure is silent: dota's `SetItemAddedToInventoryFilter`
(and the other filters) **reject the event** on error.

- **Backends:** Lua and JS/panorama.
- **Diagnostic:** the transpiler warns at each `as?` on a classpath type with no runtime class name;
  `@Suppress("UNCHECKED_CAST")` on the expression, declaration, or file accepts a deliberate cast (one whose value is
  only used behind identity comparisons or member probes).
- **Workaround:** narrow with a test the runtime can answer — an identity comparison against a known handle, a member
  probe (`hasEngineMethod`), or a contract-backed predicate. A transpiled source class or interface is unaffected
  (`as?` emits a real instance check for those).

### Named arguments on a **non-Kotlin** classpath class — collapse positionally

```kotlin
// SomeJavaType comes from a plain Java jar compiled without -parameters
SomeJavaType(id = 1, label = "x")
```

Parameter *names* and default-presence for a jar-consumed class come from Kotlin `@Metadata`. A plain
Java class has none, so java reflection yields `arg0, arg1, …`; a named argument matches nothing and is
appended positionally. (Kotlin jar classes — the normal ktox dependency — are handled correctly.)

- **Backends:** core resolution (all).
- **Workaround:** pass arguments positionally, or compile the Java dependency with `-parameters`.

### C++ data-class references: structural faces with edges

Data classes are references with Kotlin's structural faces (`==` via `ktox::eq` derefs the
member `operator==`, `copy()` answers a fresh reference, destructuring derefs). Edges:

- a data class KEYING a hashed container (`Set<Point>`, `Map<Point, V>`) is REJECTED loudly —
  identity hashing would answer wrong membership silently, and structural hashing is not
  synthesized yet;
- `groupBy`/`associateBy` whose SELECTOR answers a data-class key hit the same hazard without
  the rejection (the key type is inferred, not written) — avoid data-class keys there;
- `copy(x = …)` with argument overrides is not modeled (the emitted `copy()` takes no
  parameters — a call with arguments fails the C++ compile loudly);
- a data class with a SUPERTYPE cannot destructure in C++ (structured bindings reject bases) —
  loud compile error;
- `this` used as a value inside a data-class method does not compile (data classes carry no
  `shared_from_this`, keeping destructuring legal).

### C++ exception-family classes keep value semantics permanently

A class whose supertype chain reaches a mapped Kotlin exception throws by value and catches by
reference — the C++ exception model. Mutating a caught exception through another reference to it
is not visible, and such a class stored in non-throw contexts is also a value there.

- **Backend:** C++ (by design; documented, not scheduled to change).

### An indexed read past the end answers, where Kotlin throws

```kotlin
val xs = listOf(1)
val v = xs[5]      // Kotlin: IndexOutOfBoundsException
```

Kotlin's `xs[i]` IS `xs.get(i)`, and the bound check is exactly what separates it from `getOrNull(i)`. No backend
performs that check on the BRACKET spelling: js emits `xs[5]` and answers `undefined`, lua emits `xs[(5) + 1]` and
answers `nil`, and cpp emits `xs[5]` on a `ktox::List`, which is undefined behaviour rather than an answer at all.
The value then travels — into a field, a string, another call — and fails somewhere with no relation to the read.

The `get(i)` CALL spelling is checked in js (it throws IndexOutOfBoundsException). The two spellings are the same
Kotlin, so they should not differ.

Each backend reaches its bracket emission by a different route and for different reasons — js after `@NativeName`,
extension and member `operator get` and map/set routing; lua after its string, 0→1 list and structural-key branches;
cpp after its reference and map branches — and core has no "plain list index read" classifier for them to share. So
the fix is a design pass over that hook, not a check bolted onto three emitters, and it changes the hottest path in
every emitted program.

- **Backends:** all three.
- **Workaround:** `xs.getOrNull(i)` where the index may be out of range.

### `subList` answers a copy, where Kotlin gives a write-through view

```kotlin
val xs = mutableListOf(1, 2, 3, 4)
val sub = xs.subList(1, 3)
sub[0] = 99        // Kotlin: xs is now [1, 99, 3, 4]; ktox: xs is unchanged
```

Kotlin's `subList` is a VIEW onto the backing list: a write through it reaches the receiver, and a
change to the receiver is seen through it. Every ktox backend answers a fresh list instead, so a
write through the result reaches nothing, and the two drift apart with no signal — the slice is
correct the moment it is taken, which is what makes this easy to miss. The lua runtime documents the
deviation in its own helper, and every backend's `subList` helper builds a new list.

The BOUNDS are a separate question and are not deviations: Kotlin reports a range the list does not
hold, and all three backends throw what Kotlin throws.

- **Backends:** all three.
- **Workaround:** treat the result as a snapshot. To change the backing list, index it directly
  (`xs[1] = 99`); re-take the slice after a change to the receiver.

## 🟠 Invalid output (caught by the output check, not by the transpiler)

### C++: a generic value used across declaration-site variance

```kotlin
interface Source<out T> { fun next(): T }
class Counter : Source<Int> { override fun next() = 1 }
val src: Source<Number> = Counter()   // covariance: a Source<Int> is a Source<Number>
```

Kotlin's `out` / `in` let a `Source<Int>` stand where a `Source<Number>` is expected, and a `Sink<Any>`
where a `Sink<String>` is. A C++ template is invariant: `Source<int32_t>` and `Source<double>` are
unrelated classes, so the conversion does not compile. lua and JS carry no type arguments and run it.

- **Backend:** C++.
- **Workaround:** declare the value with the type argument its class implements (`Source<Int>`), or
  make the consumer generic in the element type rather than relying on variance.

### C++ classpath default typed as a class with no default constructor

A skipped default for a **classpath** callee value-initializes with `{}` (its true default is not in
source). `{}` is well-formed for scalars, `std::string`, `std::optional`, aggregates, and classes with
a default constructor — but ill-formed for a class type that has only a user-declared non-default
constructor, so it fails at C++ compile.

- **Backend:** C++.
- **Workaround:** pass that argument explicitly.

---

## 🟢 Rejected up front (`KtoxUnsupportedException`)

These inputs cannot be lowered correctly and are refused with a located error rather than miscompiled.

- **Lua constructor default / super-call argument that references an instance member** — a
  member-function call or a non-parameter `@get:NativeName` getter. `self` does not exist yet at that
  point, so `self:Foo()` would run on the class table. (A sibling *constructor parameter*, including a
  `@get:NativeName` one, is fine — it renders as the bare parameter.)

- **C++ object literal with an accessor-bodied property, or reading its enclosing class through a
  labelled `this`** — a behavior literal (`object : Iface { override fun … }`) over a reference-model
  supertype emits a function-local derived struct; the enclosing locals and parameters it reads are
  its members (a `val` by value, a `var` as a box the function shares with it). A property with an
  accessor body, or a read through `this@Outer`, has no such member and is rejected: read the value
  into a local first.

- **C++ `this` used as a VALUE inside a constructor/init block** — the object is not owned by any
  `shared_ptr` yet, so `shared_from_this` would be `bad_weak_ptr` at runtime. Rejected at
  transpile time (conservatively: a lambda declared in an init block counts). Move the escape
  into a method or factory.

- **C++: an enum's member reached through a supertype (`val l: Labelled = Suit.SPADES; l.label()`)**
  — an entry is a bare wire value in every target (a string in lua and panorama, an enumerator in C++),
  so a member becomes a free function taking the entry, and every call bound to the enum is rewritten
  to it. lua and panorama answer a call through the INTERFACE as well: the receiver asks the enums that
  implement its type which entry it holds. C++ has no value that is both an enumerator and a `Labelled`
  until the entry is boxed where it is upcast, and refuses the call. An enum's body properties, its
  `init`, its entries' bodies, its operators and its member extensions are lua's and panorama's too
  (`ktox-cpp/src/test/resources/conformance/cpp-failing.txt` names what stops each in C++).

- **panorama: a `yield` inside a lambda within a `sequence { }` / `iterator { }` builder that is no loop** — a
  builder's block is a JS generator, and a generator yields only from its own body. Kotlin inlines a `forEach`, a
  `forEachIndexed` and a `repeat`, and core writes a yielding one as the loop it is; a yield in any other lambda
  (`xs.map { yield(it) }`) fails the build naming the line. lua runs the block in a coroutine, where a yield
  suspends from anywhere; C++ has no builder yet (`cpp-failing.txt`).

- **A class or an object expression declaring its own equality under a host's type** — a data class, or an `equals`
  override, under a type the host makes the values of (an engine's, declared extern with its runtime name, such as
  dota's `BaseNPC`). Every target compares a host type's values as the host's objects, by identity, wherever a comparison
  reads them through that type (`==`, `contains`, a set, a map's key), as cheaply as the host's own comparison; an
  equality a program class under it declared would answer only where a comparison names that class. The transpile is
  refused naming the host type. Compare through a function of your own.

- **`super.property` read in lua / JS, of a base property with no getter body** — those targets keep
  fields on the INSTANCE, where an override that stores its own value shares the slot, so the base's
  value is gone. A base property WITH a getter body is its getter's super call on every target, as is
  `super.method(...)`; C++ scopes members by class and answers both. Give the base property a getter,
  or read the field directly.

### lua and panorama: a top-level val that reads a class still loading

```kotlin
// Moves.kt, which loads while Conditions.kt is still half-loaded in a require cycle (lua)
// or before Conditions.kt's script (panorama)
val SHARPENERS = listOf(Focus::class, Cheer::class)   // Cheer is nil in lua, a ReferenceError in panorama
```

Kotlin initializes a file's top-level values on first use; lua and panorama evaluate them as the module or script
loads. A companion's or an object's val like this one is initialized on its first read instead, so the class is there.
A top-level val is not, because it is its module's public name: hand-written lua, KV and the engine read and write the
global, and a lazy one would ignore their writes.

- **Backends:** lua (inside a tolerated require cycle), panorama (script order).
- **Workaround:** declare the value in a companion or an object, or build it inside the function that uses it.

---

### C++: the class of a value (`x::class`)

```kotlin
val kind = Focus::class      // works: ktox::classOf<Focus>
val same = x::class == kind  // refused in C++
```

A class literal of a named class is the runtime's `ktox::KClass`, which compares, sits in lists and maps and answers
`simpleName` / `qualifiedName`. A value's runtime class has no C++ face without reflection. The transpile is refused
with the literal's text and file rather than emitting something that cannot compile.

- **Backends:** C++.
- **Workaround:** test the value with `is` (`x is Focus`), or keep the class literal of a named class.

---

### C++: an extension on a companion object

```kotlin
class Counter { companion object { var created = 0 } }
fun Counter.Companion.bump(): Int { created++; return created }   // refused in C++
```

A C++ companion is its class's static members; there is no companion VALUE to hand an extension as its receiver.
The transpile is refused with the extension's name and site rather than emitting a function nothing can call.
lua and panorama run it: their companion is the class's own table.

- **Backends:** C++.
- **Workaround:** declare the function inside the companion itself.

---

### C++ reference-model gaps that surface as loud compile errors (not rejections)

The reference model changes emission only on a POSITIVE user-class classification; everything it
cannot prove keeps value shapes and any mismatch fails the C++ compile. Known shapes that land
there today, tracked as follow-ons:

- **A generic `inner class`** (`class Outer<T> { inner class Inner … }`) — an inner class's bodied
  members are defined after the outer they dereference; a generic one's definitions would be
  templates, which the emitter does not write out of line yet. A plain inner class is answered.
- **A singleton `object` with no reference supertype used as a typed value** (`val x: Any = Registry`) stays
  the value emission (rare; loud today). One extending a reference class or implementing a reference
  interface is a reference like any instance.
- **A `List<Derived>` where a `List<Base>` is declared** is a COPY of its references (Kotlin's List is covariant,
  a C++ template is not): the two share their elements, but an element added to the original afterwards is not in
  the copy, where Kotlin's is one list seen twice.
- **Container equality helpers** (`contains`, `indexOf`, `remove`, `distinct`, `minus`) compare
  reference ELEMENTS by identity until the data-class stage lands deref-aware overloads — for
  plain classes without `equals` this already matches Kotlin.
