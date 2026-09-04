# ktox backlog

Known transpiler gaps, found in production use. Newest first.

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

