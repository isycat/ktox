# ktox backlog

Known transpiler gaps, found in production use. Newest first.

## Member overloads: the contract, and the shapes refused loudly (2026-09)

A class member's emitted name is the frontend's descriptor's (`KtoxAnalysis.memberEmissionOf`):
its root's `@NativeName` or Kotlin name, plus its parameter types (`chooses_String`,
`chooses_VarargChoice`, `chooses_Fn0`) when another function of the same base name shares its
slot space — the declaring class's member scope, inherited members and companion included. An
override emits under its roots' names, with an alias forwarder per further root; every call face
(dotted, bare, named infix, callable reference, companion, interface default copy) reads the
same emission, for a source callee and for one on the classpath alone.

The contract that follows, deliberate:

- **The runtime's classes keep the runtime's names.** A member of a Java class (`java.util.HashMap`
  behind the `HashMap` alias, `StringBuilder`) or of the standard library (a built-in, or a class
  compiled into the archive the built-ins load from — `Random`, `Regex`) has no emission of its
  own: `scripted.remove(key)` is `ktox_removeKey(...)` / `Map.delete`, never `remove_K`, whatever
  the member's overloads. Keyed on the descriptor (`JavaClassDescriptor`, `KotlinBuiltIns.isBuiltIn`,
  the built-in `Unit`'s archive), not on a `kotlin.` name prefix.
- **Engine faces are extern types.** Overloads of a member are told apart by the emitted name,
  so `interface I { fun f(x: Int); fun f(s: String) }` emits and calls `f_Int`/`f_String` even
  when `I` only ever types a handle the engine provides (`external fun makeI(): I`). A type the
  engine implements must be an extern (`@NativeName`) interface or class: its members keep the
  engine's names, whatever their overloads. Not a heuristic on names — an unannotated interface
  is a Kotlin interface, and its implementors are Kotlin classes.
- **Wire format: a vararg parameter marks the suffix as `_VarargT`.** The extension free face
  shares the spelling (`declaredExtensionOverloadSuffix`), so an extension overload set that
  takes a vararg emits under a different name than a jar transpiled before 0.4.4. No such
  overload exists in ktox-dota-lib today; a pre-transpiled library that has one must be
  re-transpiled with its consumers.
- **A `@NativeName` member (short of `TranspileBehavior.NORMAL`) is never suffixed.** The
  annotation names the engine's member; two overloads under one native name
  (`@NativeName("BLoadLayoutSnippet")` over a String and over a KClass) are one engine
  function, dispatched by the engine. Two bodied definitions under one native name in a
  transpiled class are refused loudly by the declaration emitter.
- A member that would take a suffix is refused loudly when no emitted name can carry it:
  an `operator` overload (its call sites are tokens, `a + b`, `x[i]`, `f(x)` through `__call`);
  an unannotated `externalSource()` binding beside a bodied overload — it emits no
  definition and the engine's member keeps the engine's name, so declare such overloads on
  an extern type; and two DIFFERENT members of one class emitting one name
  (`interface Left { fun f(x: Int) }` beside `interface Right { fun f(s: String) }`, each
  uncontested where it is declared) — every target has one slot per name.
- `class W(d: I) : I by d` where `I` overloads a member is still refused: the forwarders are
  synthesized under the plain name. The fix is one forwarder per overload, stamped with the
  supertype member's emission and the forwarded call's `RESOLVED_CALLEE`. `Any`'s members count
  as overloads here: `fun toString(prefix: String)` in `I` shares its slot with `toString()`, so
  the delegation is refused rather than forwarded under a name the class's own `toString` holds.
- A bare call to an overloaded member of an INSTANCE-LIKE object (an object with a supertype)
  from anywhere but that object's own body — a member import — is refused: colon dispatch cannot
  ride the dotted callee stamp. "Its own body" is the object's declaration by identity, so a
  namesake (`Outer.Util` beside `Util`) is not mistaken for it.

## Lua: non-local `return` inside an if-EXPRESSION miscompiles (2026-09)

A `return` (returning from the enclosing function) inside a branch of an
if-expression lowers into the expression's wrapping IIFE and only escapes the
IIFE — the outer function continues with the expression's value = nil.

```kotlin
val x: T = if (ok) a else { log(); return }   // lua: return exits the IIFE only
x.use()                                       // runs with x = nil -> crash
```

Correct behavior: either propagate the non-local return through the lowering
(flag + early-exit after the IIFE), or refuse to transpile like Regex.replace
does. Silent miscompile is the worst of the three.

## JS: Regex.replace has no lowering (by design, errors cleanly)

`Regex.replace(input) { match -> ... }` refuses to transpile (good error). A
match-result lowering would enable it; until then callers hand-roll scanners.

## Identifiers that are reserved words in the target: no escaping in either emitter

A Kotlin parameter or local named `default`, `class`, `delete`, `new`... emits that identifier
verbatim into JS (`rowId(id, default)` failed the panorama parse check); the lua twin is the
reserved-word entry below (`or`, `then`, `end`). Neither emitter renames or brackets such
identifiers; each target needs its own keyword set applied at every identifier render site
(2026-09-04).

## Nested receiver blocks: an outer block's member used bare in an inner block stays bare

Inside `a.apply { b.apply { label } }` where only `a` has `label`, Kotlin binds the bare name to
the OUTER receiver; the lowering qualifies only the innermost block's members, so the name ships
bare (a nil global in lua, a ReferenceError in JS). Each block's own members, and the enclosing
class's, are bound correctly (2026-09-04); spell the outer one `this@apply.label` for now.

## Lua: a member named with a Lua reserved word is reachable only through calls

A member FUNCTION named `or`/`then`/`end`/... emits `Row["or"] = function(self, ...)` and every
call site (`a or b`, `a.or(b)`, `a?.or(b)`) indexes it (`a["or"](a, b)`). A member PROPERTY with
such a name (`val end: Int`) still emits `self.end` / `x.end` - a syntax error - and so do the
accessor faces (`x:end()` for a getter-backed one) and method references (`x::end`). JS has no
such limit. A LOCAL named with a reserved word (`val end = tail`) emits `local end` — a syntax error the
load check catches. Found via roshandatingsim questkit's `infix fun or` (2026-09-03) and its `val end` (2026-09-04).

