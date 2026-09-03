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

## Lua: a `T.() -> Unit` block does not bind its implicit receiver

A lambda typed with an extension receiver (`script: SequenceScope.() -> Unit`, invoked as
`script(scope)`) emits its body with the receiver's members as bare globals: `speaker says x`
became `says(speaker, x)` with `speaker` unresolved (roshandatingsim questkit sequences,
2026-09-03). Member extension functions declared inside a class lose their extension receiver
the same way (`function Scope:or(other)` with `self` standing in for the String). Workaround:
plain lambdas with the words as members of the enclosing object, and top-level extensions.

## Lua: an infix MEMBER call lowers as a free function

`speaker says x` with `infix fun says(...)` a member of SpeakerRef emitted `says(self:getSpeaker(), x)`
- a bare global - while a top-level `infix fun SpeakerRef.says(...)` emits `SpeakerRef_says(...)`
correctly (roshandatingsim questkit sequences, 2026-09-03). Infix members must lower as
`receiver:method(arg)`. Workaround: declare infix verbs as top-level extensions.
