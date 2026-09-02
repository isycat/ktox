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

## ktox-dota: generateKotlinTypes drifts from the committed lua types

Editing a panorama override (ApiOverrides.kt / DotaPanels.kt) changes a generator input hash,
and the next build regenerates EVERYTHING - including dota-lua-types Api.kt/Enums.kt - and the
fresh lua output differs from what is committed: Vector fields become `Float? = null`, 21 enum
lines (ConVar flags among them) drop, `Convars.registerCommand` starts wanting a ConVarFlags.
Consumers (pocket2, roshandatingsim) compile against the COMMITTED generated files, so a regen
silently breaks them. Until the generator matches its committed output, the committed generated
lua types are the contract: restore them after any override edit and refresh source-hashes.json
only. Root cause to find: the lua-side generator (or its dota api dump input) changed after the
last committed generation.
