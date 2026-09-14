# ktox backlog

Known transpiler gaps, found in production use. Newest first.

## Library sources read beside a dependency's classes are not transpile inputs (2026-09-14)

In a composite build (`includeBuild`) a project dependency reaches the transpile classpath as its classes
directory, and `KtoxLibrarySources` reads the library it ships from beside that directory:
`build/resources/main` and `build/generated/<lang>-library-resources`. Neither is an input of the
consuming transpile task, so a dependency whose transpiled output changed while its classes did not leaves
the consumer up to date with a stale copy. A published jar does not have the problem, since the jar is the
input, and pocket2's own multi-project build transpiles its shared module first and changes its classes
with any source change. ktox-dota-lib hit the same gap on its `classpath:ktox_dota.lua` source and now
declares that file itself. Declaring the sibling directories in core needs care: within one build they are
another task's outputs, and reading them without a dependency fails Gradle's validation.

## A non-local `return` inside an inlined lambda is refused, not lowered (2026-09-14)

`events?.let { return listOfNotNull(aimed?.asPocketUnit) }` is valid Kotlin: the lambda is inlined and the
`return` leaves the enclosing function. Every target lowers the lambda to a closure, so ktox refuses it
(`rejectNonLocalReturn`, `rejectNonLocalReturns`) rather than emit a return from the closure alone.
Lowering a statement-position scope function, or a `forEach`, to an inline block would accept it. The
refusal is a recorded decision, so changing it is the owner's call.

## dev re-emits what a change reaches, and a started session re-emits nothing (2026-09-12)

The 2026-09-11 session re-emitted the whole module on any declaration-shape change, exactly like the
build. `dev` now re-emits only what a change reaches (`ReemitPolicy.AFFECTED`; the build keeps
re-emitting everything). `KtoxDeclarationShapes` records one shape per declaration: its signature
text, the inferred type of a declaration with no declared type, default-value text, inline bodies,
const initializers, class kind, type parameters and constraints, plus each file's header.
`KtoxAffectedFiles` re-emits the changed files and every file mentioning a changed name, through
signatures and inferred types to a fixpoint (operator conventions count as mentions). Shapes live in
the transpile task's incremental state directory (`build/ktox/<task name>`), an output of the task, so a
session started after the build, or after a build-cache restore of it, inherits them.

A declaration reshaped only in its default values' text reaches less. Shapes record each parameter
default apart (a digest per parameter, beside a shape hash with the defaults masked), and such a
change re-emits a file only when it USES the declaration leaving a changed argument out: a call, a
supertype call, an annotation, a callable reference, a constructor delegation. That is every way a
default's text crosses files — a zero-argument value-class construction, a Dota2Class subclass's
supertype call, a panorama view's child construction — told by syntax, without core knowing any of
those emitters. A typealias of the declaration counts in full; an aliased import affects its file.
On pocket2 the default edit that re-emitted 107 files (14 s) now re-emits 1 (0.9 s), and every
harness edit still matches a fresh full emission.

ktox-dota's dev compiles its compiled-class pipelines (KV specs, layout renders) incrementally through
the Kotlin Build Tools API, warmed at low priority after startup. A KV spec edit on pocket2 went from
16–22 s to 0.7 s, a view change's full render from 11–13 s to about 4 s. Compiling only what the
specs or views reach was measured first and buys nothing: pocket2's KV specs reach 129 of its 148
lua files, its views 45 of 47.

Those compiles sit on the shared modules' classes, which dev recompiles in place — and the Build
Tools implementation caches the classpath snapshots it loads in memory, by file, for as long as its
loader lives. A snapshot rewritten under the same name was never read again, so after a shared edit
the KV and render compiles diffed against the old shared classes, saw nothing change, and kept
classes compiled against them: a changed shared constant, signature or inline body never reached
the KV files or the layouts. Each state of a classpath entry now gets a snapshot file of its own.

Each dev session also loaded the Build Tools implementation into a class loader of its own, and
those loaders were never collected: six dev start/stop cycles in one pocket2 daemon kept five of
them, 2,129 classes and 12 MB of metaspace a restart. The implementation now loads once per JVM and
every session shares it: +0.66 MB a restart, well inside the consumers' 2 GB metaspace, and a warm
restart's warm-up drops to about 0.2 s because nothing reloads.

A cold dev (the first after `clean`) compiled the shared, lua and panorama modules whole again, 32 s
on pocket2, right after `gradlew dev` had compiled them. Each output now starts from the build's own
compile: it is laid out as a module build directory is, KGP's caches and classes are copied in, and a
record the plugin writes around each `compileKotlin` (the sources it saw, by content, beside a digest of
its `last-build.bin`) hands the compiler exactly what changed since. pocket2's warm-up after `clean` is
2.8 s, the example's 3.8 s. The record lives in a directory the compile declares as an output, so a
build-cache restore brings it back with the caches it describes. It must be a directory: KGP's
incremental compiler creates every output of the compile task as a directory, and the first published
record, a file output, failed every consumer compile when the build cache tried to pack it.

Every full layout render also recompiled every `.dota.xml.kts` script, 2-4 s on pocket2. The renderer
keeps each script's compile while the script's text and the ABI of the classes it compiles against are
unchanged — a classes directory's classpath snapshot, which an ordinary body edit, a lambda or an
inlined builder body leaves alone — and a view save evaluates the kept compiles: pocket2's scripts cost
about 0.5 s a render. The render line says how many scripts it kept and compiled; the first version
of this cache was never installed, and nothing said so.

A cold start also lost what `clean` deletes and a build-cache restore never brings back. The transpile
tasks kept their declaration shapes in their temporary dirs, so after `clean` every session re-emitted
its whole module (pocket2's lua: all 148 files, 42 s to ready); the shapes now live in a cached output.
The Panorama resource compile kept its source listing in a temporary dir too, and without one it rebuilt
the whole compiled tree (5.7 s on pocket2); with no listing it now reads the compiled tree as its own,
rebuilding only when a compiled file's kind names no source. The Panorama load check spent 4 s of each
pocket2 check on stub panels whose `GetParent()` never ended; the chain now ends at `Hud`, and the check
takes 0.2 s.

Measured on the published snapshots, `clean` then `dev` with a warm build cache: every session finds its
output current and re-emits nothing. pocket2's Lua session is ready in 2.2 s instead of 42 s, its
Panorama session in 2.8 s instead of 25 s, its resources compile in 1.5 s, and its load check takes
0.3-0.4 s. The example's sessions are ready in 0.4 s and 1.7 s, down from 6.8 s and 7.8 s. The Gradle
build before the sessions takes 18 s on pocket2 and 10 s on the example, and the warm-up after it 5 s
and 6 s.

A KV spec edit that changed a VALUE still re-emitted most of pocket2's lua module (`+119 affected`,
19–28 s; the comment-only probe the earlier timings used never reshapes anything). A reshaped class
added its supertypes' names to the changed set, so one ability's `@AbilityKv(cooldown = …)` reached
every file mentioning `AbilityLua`; and any import change named every declaration of its file,
members included. A supertype's subtype set moves only when a declaration appears, disappears or
changes its supertypes, and an import reaches another file only through an outward shape spelling
the name it brings in — a star import still counts in full. Shapes record each import by that name
(format v3).

A reference spelled with its package (`com.acme.shared.LIMIT`) reached both targets as written — a
nil global in lua, `com is not defined` in a panorama script — and required nothing. The lowering
rewrites it to the imported bare name before anything stamps, moving the node so the frontend's
bindings stay attached, and rejects it where the bare name would reach something else. Only a
declaration the program emits is rewritten; a qualified classpath name (`kotlin.collections.List`
beside a source class `List`) stays with the descriptor routing that already served it. dev's KV and
layout closures follow such references too, in sources and in layout scripts: a spec reading
`b.LIMIT` with no import regenerates when the file declaring it changes.

Shapes include the library symbol index, read off the classpath with any live overlay layered on top
— the same in the build and in dev. Recording only the overlays made every dev session start by
re-emitting whatever mentions a library symbol (136 lua and 35 panorama files on pocket2). A module's
own declarations now resolve from its sources: a library module's classpath carries its own classes
dir, whose generated resources hold its PREVIOUS build's symbol index, and that index outranked the
sources — a moved declaration resolved to its old file in the build, and to its new one in dev.

A consumer session reads a live dependency session's output tree and symbol index
(`KtoxLibraryOverlay`) instead of the dependency's stale artifact. In ktox-panorama,
compileDotaXmlKts records the layouts it produced and copyPanoramaLayout prunes copies of deleted
plain layouts against that record (Gradle's `Sync.preserve` honours only string patterns; a Spec
there is silently dropped). A facade class whose method signatures name a class missing from the
classpath no longer crashes `@NativeName` extension resolution.

Verified by ktox-dota's opt-in `parityHarness`: real edits (getter, data/undata, default value, moved
declaration, unused declaration) applied to a copy of a consumer's sources, each incremental batch
compared with a fresh full emission, then reverted. It found a panorama view bug in ktox-dota: an
object view's `init {}` is its static initializer, so a second transpile in one classloader (every dev
re-emission, a warm build) silently emitted the class-sweep selector fallback. With that fixed, every
module of pocket2 and the example addon — lua, panorama and shared — was byte-identical after every
edit.

Known costs, not fixed:

- Emission runs in parallel for large batches since #132 (2026-07-24). It is not the cause of any dev
  difference: serial and parallel emission gave identical harness results.
- A changed STAR import still counts every declaration of its file: the names it brings in are the
  package's content, which shapes do not know for a classpath package. On pocket2, widening one
  import to `*` re-emitted 111 lua files (16.7 s). Neither consumer has a star import in its
  sources (pocket2 runs ktlint's no-wildcard-imports).

## A dev watch session IS the build's pipeline, batch after batch (2026-09-11)

The 2026-09-10 fix below made the sessions' FIRST transpile match the build. Every batch after it
still ran a private pipeline — one file re-parsed, every other cached tree left LOWERED from the
previous batch, the K1 module rebuilt over that mixed world — and configured from the DSL
extension, not the task (no `com.isycat.ktox.` skip prefix, no `$.Msg` for panorama's println, no
`preserveOutputs`, a hardcoded exclusion the JS task never applies). It also never re-emitted the
untouched files a declaration-shape change invalidates (`KtoxApiSignature`), never refreshed a
companion lib a save started needing, and never wrote a source map.

Replaced rather than patched. `KtoxWatchSession` (core) runs `KtoxTranspileRunner.run` — the work
actions' own pipeline — over one persistent parser, handed in through the runner's new caller-owned
parser face. Two parser primitives make a persistent parser equal to a fresh one: `restorePristine`
re-parses every tree the previous batch lowered in place (a K1 module may only be built over
pristine trees, and the memo would otherwise serve the mutated one), `forgetFile` drops a deleted
source from the module. The language emission steps (`LuaTranspileStep`, `JsTranspileStep`) are
extracted from the work actions and shared. `initialBuild` is the same incremental run with nothing
changed: given the build task's own temporary dir as scratch, a session started after that task
finds the shape signature current and re-emits nothing — the staged tree IS the task's; a missing
signature or a missing expected output re-emits everything. `KtoxSourceClosure` answers which
sources a set of seeds can reach (same package, star imports, explicit imports, transitively) — for
a consumer's pipelines computed from COMPILED classes (a dota addon's KV specs and layout renders),
which must re-run on a save inside that closure and must not run a kotlinc pass on every other save.

Pinned by the parity tests: a body edit, a shape change, a resolution-source change and a deletion
after the initial build each produce byte-for-byte what a fresh session's full build produces, and
a second session over a current tree re-emits nothing. On pocket2 every edit kind (lua, shared,
panorama, layouts, styles, images, resources, KV bases, addoninfo, tools content, raw lua) was
applied against a running `dev`, and a full `syncAddon` afterwards changed nothing in the live addon.

## The dev watch sessions emit what the full build emits (2026-09-10)

pocket2's `gradlew dev` differed from `syncAddon` in 70 files on its very first transpile and refused
three more. Two gaps, both in the watch sessions rather than the transpiler:

- **The lua companion-lib scan pre-lowered every tree.** `KotlinToLuaWatchSession.initialBuild` ran
  the instance `detectStdlibLibs(files)`, which built a throwaway `LuaFileTranspiler` per file UNDER
  the transpiler classloader — and construction under it lowers. Each tree was lowered alone, with no
  other file in view, and marked `LOWERED`; `parseFile`'s content memo handed that same tree to the
  real transpile, which never lowers twice. Every extension over a receiver declared in another file
  came out as a colon method (`function PocketUnit:heal(amount)`) while its callers called the free
  face. The session now runs the static scan the full build and the JS session use (no classloader,
  no lowering), and the instance method delegates to it.
- **Neither session took resolution sources.** The full build parses a local project dependency's
  sources as resolution context (`KtoxTranspileTask.resolutionSources`, wired by the dota plugin for
  every shared module). Both sessions now accept `resolutionSourceDirs`: parsed into the cache, the
  symbol index and the analysis module, never transpiled, never kept by the orphan sweep, re-parsed
  without emitting on a change. Without them a shared value class was unresolvable in dev and
  panorama constructed `new ItemSlot()` where the full build writes the erased value.

Pinned by `LuaWatchSessionParityTest` (both shapes, run under LuaJ) and `JsWatchSessionParityTest`.

## An extension binding is the engine's method, and a renamed safe call keeps its false (2026-09-10)

dba7d9b7 sent every BOUND top-level source extension through `rewriteAmbiguousExtensionCall`, which
until then only saw a name declared several times. Two shapes pocket2 leans on broke at once (207
of its 294 sims failed on the published snapshot):

- **An extension binding** — `@NativeName("GetHealth") private fun DotaPocketUnit.engineHealth(): Int
  = externalSource()` — emits no definition, yet was renamed onto the free face it would have had:
  `DotaPocketUnit_GetHealth(unit)`, a nil global on every engine read. Both the call and the infix
  site now leave a binding to the rename resolution, which writes `unit:GetHealth()`.
- **A safe call renamed onto a free face** skipped `classifyBooleanResult`, which ran after the
  renames: `holder?.hasEffect(X)` lost `ktox_safe_result`, so a `false` result became nil under the
  `and/or` guard and `holder?.hasEffect(X) == false` answered false. Classification now runs first,
  for every rename.

Pinned by lua `ExternViewMemberCallTest` (run under LuaJ against a hand-written handle) and its JS
twin `JsExtensionBindingCallTest`.

## The emission record: what a jar says ktox emitted (2026-09-08)

The round-8 blocker below is CLOSED. The fact a consumer's frontend could not derive — whether a
jar class is one ktox EMITTED or one that only TYPES a foreign object — already rides every
emitting jar: `META-INF/ktox-<lang>-symbol-index.properties`, written beside the transpiled output
by the library plugins, names every top-level declaration a library emitted. A jar that emits
nothing (`ktox-panorama`'s layout DSL, the dota type shapes) carries none.

- `KtoxLibrarySources.readEmittedDeclarations(classpath)` reads every such index on the classpath;
  `KotlinParser` registers the union for the project it owns
  (`KtoxAnalysis.registerEmittedDeclarations`), keyed the way the standard-library archive is.
- The three faces that assume a ktox emission now ask it: `boundPropertyOf` (a classpath property
  reads `getX()` only for a recorded class), `implementedInterfaceNames` (a classpath interface is
  named only when recorded — a source one always is) and `extensionEmissionOf` (a classpath
  extension carries a ktox free face only when recorded). Everything unrecorded keeps the by-name
  route, which reads a property as a field and names no foreign interface: exactly round 7.
- The test libraries `overloadlib` and `overloadlib2` carry a record in each language module's
  test resources, as a real library's jar does; `nativeshapelib` deliberately carries none, and
  `a classpath shape over a foreign object is read as fields, never as ktox emitted it` runs a
  consumer against a hand-written native object (fields, no accessors) in both languages.

Still open, unchanged by this: a top-level FUNCTION's face (`topLevelEmission`) is not asked of the
record — round 7 shipped it and the addon's build is verified on it — and the jar-shape gaps listed
below (a classpath extension PROPERTY, a callable reference's suffix, the dotted `invoke`, the JS
generic receiver name, the interface default's accessor copy).

## Round-8 review: the classpath face needs a fact the jar does not carry yet (2026-09-08, CLOSED by the record above)

be76f71b is NOT published; mavenLocal 0.4.4-SNAPSHOT is 758db15f. The adversarial review of
be76f71b (the addon transpiled in the ktox-dota plugin's resolution shape, two fresh JVMs per
commit) found:

- **REGRESSION, silent, in the addon's real build.** `boundPropertyOf` reads a classpath
  property with a non-default getter as `getX()`. `com.isycat.ktox.panorama.dsl.Panel`
  (panorama-layout-kts, a jar in every shape) declares `open val actualuiscale_x: Float? get() =
  null` as a typed shape over the NATIVE Panorama panel, so `anchor.actualuiscale_x` and
  `this.plate.actuallayoutheight` now emit `anchor.getActualuiscale_x()` /
  `this.plate.getActuallayoutheight()` in ItemContextMenu.js and DialogPanel.js - the native object
  has fields, not accessors. 14 more files gain `__ktox_interfaces` lines naming JVM layout-DSL
  interfaces (`PanoramaElement`, `PanoramaEventSource`) and dota extern types (`CDOTA_Modifier_Lua`,
  `CDOTA_Buff`) that no emitter ever wrote a table for. The recorded contract ("an engine face is
  an extern/@NativeName type") is not one ktox's own DSL library follows, and a consumer's
  frontend cannot tell a jar class ktox EMITTED (questkit's `QuestDef`, whose `getIsResolved()`
  exists) from a jar class that only TYPES a native object (`Panel`). The fact has to ride the
  jar: the library emitter (the ktox-dota shared/library plugins) writes an emission record next
  to its transpiled output - which classes, properties (accessor or field) and interfaces it
  emitted, under which names - and `KtoxAnalysis` reads it through the class's archive (the same
  archive identity `isStandardLibrary` keys on). Until then `boundPropertyOf` and
  `implementedInterfaceNames` must answer only for classes with such a record, else the
  round-7 by-name route; this is the fix to make before be76f71b can be published.
- **Jar shape, still open**: a classpath extension PROPERTY (`val String.continues: Choice`,
  Sequence.kt) reads as a field (`("x").continues` = nil) - `ExtensionEmission` covers functions
  only; a callable reference to a classpath extension drops its overload suffix (`r::says` ->
  `Ref_says` beside the library's `Ref_says_String`); an extension `operator fun invoke` through a
  DOTTED property takes the holder as receiver (`h.v(3)` -> `Voice_invoke(h, 3)`); a JS generic
  receiver names differ between declaration (`T_N_ext_twice`) and consumer (`Line_N_ext_twice`);
  a consumer class implementing a classpath interface with a DEFAULT getter-backed property gets
  no accessor copy in the jar shape.
- **Operators by the PSI keyword, both emitters**: an override of an interface's operator without
  the `operator` keyword (legal Kotlin) routes `5 in a` to the runtime's `ktox_contains` (lua,
  `collectOperatorOverloadClasses`) and `a[3]` / `a + 4` / `a < b` to raw JS; JS `1 in a` on a
  program `contains` emits `a.includes(1)` regardless. `KtoxAnalysis.isOperator` exists (round 8)
  and is read only by the class emitter's metamethods.
- **Pair and math lowerings, the other emitter each**: JS `mapOf(e to 3)` on a program member `to`
  emits `new Map([[e, 3]])` (the member call vanishes); lua `2.0.pow("s")` bound to a program
  extension `Double.pow(String)` emits `ktox_math.pow(2.0, "s")`.
- **Resolution shape, questkit's own shape**: a stdlib-bound Pair read `l[0].first` is claimed by a
  program extension named `first` declared in another resolution source (`fun Ref.first()`):
  emits `l[1].first` (nil) where the jar shape emits `l[1][1]`.
- **Reserved words, still partial**: only a top-level FUNCTION named with a lua keyword is refused;
  a top-level `val end`, a parameter `local`, a class property `end` still emit the raw word.

## The rule in the emitters and on the jar: the descriptor's face, no marker (2026-09)

- **A classpath extension is routed by its descriptor, marker or no marker.** `ExtensionEmission`
  carries the whole free face the declaration emitted under — the Kotlin name; the receiver as
  written (`receiverBase`, lua's prefix and the built-in test); the classifier it expands to
  (`receiverClassifier`, JS's prefix); the class prefix the declaration side composed
  (`receiverPrefix`: the receiver class's `@NativeName`, else the base; null for a built-in
  receiver, whose prefix is each language's own); the overload suffix — read off
  `descriptor.original`, since a call's descriptor is substituted (`T := Leaf`). Each emitter
  composes it for a call the frontend bound to a classpath extension
  (`KtElement.boundClasspathExtension`: an extension with no source declaration and no
  `@NativeName`) on the dotted face, the named infix and the bare call through a local: lua
  `SpeakerRef_says_String(wisp, "hello")`, `string_goesTo(...)`; JS
  `SpeakerRef_N_ext_says_String(...)`. The emitters' by-name maps admitted a jar's extensions only
  under `@file:KtoxLibrarySource`, so questkit — built by the shared plugin with
  `treatAllAsLibrarySource = true` and no marker — emitted the bare `says(self.speaker, "...")`
  in lua and the infix verbatim in JS. The by-name map (`classpathExtensionFunctions`) stays as
  the fallback for a call the frontend did not bind, gated by the archive a facade loads from
  (the standard library's facades route nowhere) instead of the marker: to a consumer,
  `treatAllAsLibrarySource` and the marker are one fact.
- **A classpath property reads through the accessor its descriptor declares.**
  `KtoxAnalysis.boundPropertyOf`: a member of a program class (not runtime-owned, not an extern
  face, no `@NativeName` on the property or an accessor, not `external`) with a non-default
  getter or a delegate reads `getX()` and writes `setX(v)` for a non-default setter. The answer
  rides `RESOLVED_PROPERTY` onto the `this.x` a bare read is respelled to (a synthesized node the
  binding cannot be asked of), and `resolveMemberPropertyAccess` reads the binding or the stamp
  ahead of every by-name route: `h.groveQuest:getIsResolved()`, `scope:getSpeaker()`,
  `QuestKit2.getQuests()`, `self:getSpeaker()` inside a receiver lambda. A plain field keeps the
  by-name route, which answers the same. A bare read of an inherited classpath getter-backed
  property is spelled on the innermost `this` when the frontend binds it there
  (`bareReadBindsInnermostThis`).
- **An ABSTRACT classpath property is the implementor rule's, not the descriptor's.** The by-name
  route reads it as a FIELD — the source-side rule for an interface nobody in the program
  implements (a typed shape over foreign data, `CScriptHeroList.potato3`). Open: a library
  interface's abstract property whose LIBRARY implementor computes it (`override val id get() =
  …`) answers nil to a consumer's interface-typed read in the jar shape, while the library's own
  reads called `getId()`; whether the library emitted accessor reads is the implementor rule's
  answer over the LIBRARY's program, a fact of no descriptor. The jar would have to carry it (a
  class-file annotation the library emitter writes on the interface, or a manifest resource
  beside the transpiled output) for a consumer's frontend to read. The same shape from the other
  side: a consumer class backing a CLASSPATH interface's abstract property with a plain field
  emits no `getX` accessor (`fieldBackedAbstractProperties` walks source supertypes only).
  Questkit has no abstract property among its read faces — `Sequence.id`, `QuestDef.isResolved`,
  `SpeakerScope.greetPrompt`, `QuestKit.quests` are getter-backed.
- **A class's interface list is the frontend's supertype closure**
  (`KtoxAnalysis.implementedInterfaceNames`): every interface that is not the runtime's, source
  or classpath, under its emitted name, through superclasses and the interfaces' own supertypes,
  so `Consumer.__ktox_interfaces = {"Hook"}` is written for a library interface and the library's
  `x is Hook` answers true. The source-only walk dropped a classpath interface, and a class
  written to satisfy a library's interface never satisfied its `is`. A classpath extern interface
  is listed under its native name, as a source extern always was.
- **The emitters' own name-keyed lines, closed.** Lua's Pair lowering (`a.to(b)` → `{a, b}`, the
  safe form, the pair argument inside `listOf`/`mapOf`) applies only to a call bound to the
  standard library (`KtElement.boundToStandardLibrary`, the `STANDARD_LIBRARY_CALLEE` stamp) — a
  program member named `to` is `e:to(3)`, where the plain-dot chain built `{e, 3}` from the name.
  JS's `kotlin.math` lowerings (`Math.pow`, `Math.round`) apply only to a call bound to the
  stdlib; the file-level import flag (`usesKotlinMath`) is gone — a program member named `pow`
  beside any math import emitted `Math.pow(v, 2)`. JS's extension claim
  (`renderExtensionSelectorCall`) refuses a call bound to the stdlib — `s.let { }` beside
  `fun Sub.let(String)` emitted `Sub_N_ext_let(s, (it) => …)`. Lua renders a `LOCAL_INVOKE` call
  as the extension's free face (`Voice2_invoke(v, 4)`, source and jar shapes) where it emitted
  `v:invoke(4)` and the plain `v(4)`. Lua's operator metamethods read `KtoxAnalysis.isOperator`
  — the descriptor, through the overridden chain — so an override of an interface's
  `operator fun invoke` written without the keyword gets its `__call`. A top-level function named
  with a lua reserved word (`fun repeat(x)`) is refused with its name, as a local one is.
- **Pinned at runtime:** `Lua/JsClasspathLibraryFacesTest` — the marker-free `overloadlib2`
  fixture in the jar shape and the resolution shape: the questkit extension faces with suffixes,
  the getter-backed properties, the interface membership, the invoke faces, the receiver-lambda
  dialog shape — and `Lua/JsEmitterCalleeRuleTest`; `KtoxAnalysisFactsTest` pins the emission
  facts, the operator-ness and the interface closure.
- **Name-keyed lines that stay, each behind a guard:** `classpathExtensionFunctions` (the by-name
  fallback for a call the frontend did not bind, stdlib facades excluded by archive); lua's
  `resolveUnaryOverload`/`collectOperatorOverloadClasses` (the PSI keyword names the classes
  whose locals take `x:invoke()`; an override without the keyword rides `__call` instead — both
  run); JS's `resolveLocalVariableType` for a local's extension invoke (the type is read off the
  PSI); the collection factory a pair argument sits in is the stdlib classification's, the pair
  itself the binding's.
- **Found beside, open:** a program MEMBER FUNCTION named as a stdlib PROPERTY
  (`class Sub { fun size(): Int }` anywhere in the file) claims the name for every qualified
  access (`claimsQualifiedAccess`), so `items.size` on a `List<Int>` field loses the stdlib
  lowering — `this.items.size`, undefined in JS; `self.items.size`, nil in lua. The claim should
  be the frontend's binding of the READ, not a same-named member of any class. A callable
  reference to a classpath extension (`v::says`) was not probed.
- **Still refused, as recorded below:** by-delegation of an overloaded member, two different
  members under one emitted name, operator overloads, a stdlib supplied as a class directory, a
  bare extension reference bound through an OUTER receiver, a bare member call bound through an
  outer BLOCK's receiver, a local or top-level function named with a Lua keyword.

## The rule, structural: a bound program callee never enters a by-name pass (2026-09)

- **One early return per call face.** A call whose `RESOLVED_CALLEE` is a PROGRAM declaration
  (`ResolvedCallee.isProgramDeclaration`: a member ktox emits, a top-level or local function, an
  extension — source or classpath) is named and routed by that descriptor before any by-name pass
  runs: the bare face returns for a call THROUGH A VALUE (`rewriteBareCallee`, beside the bound
  member and free routes it already had), the dotted face returns for a member (its emission's
  name), an extension (its own `@NativeName`, the free face being `rewriteAmbiguousExtensionCall`'s)
  and a package-qualified free function (`rewriteSelectorCallee`), the named infix
  (`rewriteInfixCallee`) and the callable reference (`rewriteCallableReference`) take the same
  three answers. Each by-name helper also refuses a bound program callee itself
  (`boundToProgramDeclaration`): `classifyScopeFunction`, `classifyStdlibSelectorCall`,
  `classifyStdlibBareCall`, `classifyLocalInvoke`, `enforceBareExternCall`,
  `enforceExternCallResolution`, `memberImportCalleeTarget`, and `classifyBooleanResult`'s
  fixed-return table; `resolveCallNativeName`, `companionCalleeTarget` and
  `extensionCallTarget`/`selectExtensionOverload` are reached only from the unbound branches.
  Not a program declaration on the call face: an override of one of `Any`'s members
  (`ResolvedCallee.overridesAnyMember` — a data class's synthesized `toString`, an explicit
  `equals`), whose call is the runtime's protocol (`ktox_tostring(x)`, the comparer) whatever
  class overrides it, so the language lowering keeps rendering it.
- **A bare call through a value is the value's call.** `val d = Doubler(); d(3)` beside
  `import p.Reg.d` emitted `Reg.d(3)` (the import's body ran); beside
  `@NativeName("EngineThing") external fun thing(x: Int)` a local `thing` emitted
  `EngineThing(4)`; a local named `run` was classified as the scope function. The
  `VariableAsFunctionResolvedCall`'s `invoke` is the callee and the value's name is its own: a
  local's, or an engine-bound property's `@NativeName` (`ImplicitReceiverBinding.valueNativeName`
  — panorama's `DollarStatic` behind `@NativeName("$")`, whose call is the engine's plain call).
  An EXTENSION `invoke` through a local is stamped `LOCAL_INVOKE` (`valueIsLocal`) for the
  emitters' face-on-the-local's-type rendering; a member `invoke` rides `OPERATOR_INVOKE_CALL`.
  In JS a dotted property invoke (`h.handle(5)`) now renders `h.handle.invoke(5)` — the method
  form was "not a function"; lua rides `__call`.
- **A dotted call to an UNCONTESTED member is that member, on the classpath too.** A jar class
  `Scoped { fun let(n: Int); fun map(x: Int); fun first(); fun also(tag: String) }` called
  dotted, safe (`?.`) and chained emitted `ktox_let(s, 2)`, `ktox_map(s, 4)`, `ktox_first(s)`,
  `ktox_also(s, "b")` in lua and `(2)(s)`, `("a")(self)`, the array `remove`/`first` lowerings in
  JS: no SOURCE symbol answered for the compiled receiver, so the by-name classification claimed
  the stdlib's name. The member's emission routes it, `s:let(2)` / `s.let(2)`, contested or not.
- **A classpath extension overload set routes by its descriptor beside an unrelated same-named
  source extension.** `fun QuestModule.decorate(Int)`/`(String)` and questkit's
  `PlayerVoice.chooses(String)`/`(() -> String)`/`(Choice)` from a jar, with a source
  `fun String.decorate`/`String.chooses` in scope, emitted `QuestModule_decorate(m, 1)` and
  `PlayerVoice_chooses(v, "Okay")` — the by-name arbitration over every declaration of the name
  picked among the source set and stamped no suffix. A bound extension takes its SOURCE
  declaration or its `ExtensionEmission` (receiver base + suffix); the by-type arbitration serves
  an unbound call only; lua's ambiguous-candidate selector path now appends the stamped suffix as
  its other two paths did.
- **The standard library's own function is the lowering's, whatever member shares its name.**
  `Plain().also { }` beside `fun Plain.also(x: Int)` — the frontend bound the block to `kotlin.also`
  (`STANDARD_LIBRARY_CALLEE`), and the by-name claim of the receiver's member vetoed the scope
  function (`classifyScopeFunction`, `classifyStdlibSelectorCall`); the stamp now outranks the
  claim, as it already did on the bare face.
- **Pinned at runtime** (Lua/JsFrontendCalleeRuleTest): under one name every claimant at once — a
  member import, the stdlib scope function, an extern binding, a top-level function, an unrelated
  extension, an extension on the class, a companion overload, a classpath member — on every face:
  bare member, bare top-level, bare through a value, property invoke bare and dotted, bare
  extern, bare and dotted companion, dotted member uncontested and contested, dotted classpath
  member, safe call, infix and dotted extension, unrelated extension, callable reference, member
  import, extern, the stdlib's own `also { }`.
- **Name-keyed lines that stay, each behind a guard:** `rewriteNativeKClassLiteralArgs` (an
  ARGUMENT lowering: a `::class` literal passed to a `@NativeName` member declaring `KClass` at
  that position, matched by reflection over the receiver's compiled type — runs for bound
  members too, touches nothing else); `rewriteExternSubInterfaceBoundCall` and
  `rewriteExternInterfaceDefaultCall` (the extern-interface binding idiom, keyed on the
  receiver's extern type, ahead of the descriptor route); a CONSTRUCTOR call (not a program
  callee here: `resolveCallNativeName` names a `@NativeName` class, `classifyExternalDataConstruction`
  reads the compiled data class); the emitters' extension maps (keyed by Kotlin name, arbitrated
  by the stamped receiver base and suffix) and JS's `resolveLocalVariableType` for an extension
  `invoke` through a local (the "through a local" fact is the binding's, the type is read off the
  PSI); `classifyFunctionPropertyCall` and `classifyExplicitInvoke`'s PSI fallback (a function
  type's `invoke` is the stdlib's, so no program callee is bound — a CLASSPATH function-typed
  property called `recv.cb(5)` is still a method call: open).
- **Still refused, as recorded below:** by-delegation of an overloaded member, two different
  members under one emitted name, operator overloads, a stdlib supplied as a class directory, a
  bare extension reference bound through an OUTER receiver, a bare member call bound through an
  outer BLOCK's receiver, a local function named with a Lua keyword.

## A bound member's route is its descriptor's; the outer this is captured (2026-09)

- **A bound MEMBER call never enters a by-name pass.** In `rewriteBareCallee` a call the frontend
  bound to a member ktox emits (`ResolvedCallee.isBoundMember`: a class's, an object's, a
  companion's, an enum's synthesized `values`/`valueOf`) is routed by its descriptor alone — the
  receiver binding, the emission's name, `StaticOwner` — and returns before
  `resolveCallNativeName` (the reflected facade walk), `classifyStdlibBareCall`,
  `enforceBareExternCall`, `companionCalleeTarget` and `memberImportCalleeTarget`, which decide by
  whatever else in scope shares the name and run only for a call the frontend did not bind. A
  static member's table is the descriptor's owner: a companion's, a named object's (its body, a
  member import, a nested declaration alike), an enum's. The walk over the file's imports handed
  a bound INHERITED member to a same-named `import Reg.objective` (Kotlin scopes the implicit
  receiver's members ahead of an explicit import — `Reg.objective(...)` ran the import's body),
  and a CLASSPATH object's member import to a bare global.
- **A property invoked bare is the property read and its class's `invoke`, in every shape.**
  `OPERATOR_INVOKE_CALL` keys on `KtoxAnalysis.operatorInvokeIsMemberCall`: the invoke's owner is a
  class ktox emits — a source class or a classpath one, a library's handle class from its jar as
  much as from its sources — and not an extern (definition-suppressed) face such as panorama's
  `DollarStatic` behind `$`, the runtime's, an `external` or literal-replaced invoke. The by-name
  test for a SOURCE declaration of the owner handed every classpath handle to the method form:
  questkit's `wingmanBriefing(hidden = true) { }` on a `questHandle(...)` val emitted
  `self:briefing(nil, nil, true, ...)` from the jar — the module as `invoke`'s first argument —
  and `self.briefing:invoke(...)` from the sources. Both shapes emit one program now.
- **A bare member call bound through an OUTER class's `this` is captured where the object
  expression is created.** The lowering spells it `this@Outer.name(...)` (the this-expression
  carrying its declaration by identity, `THIS_TARGET`) and stamps every object expression between
  the call and the outer declaration (`CAPTURED_OUTER_THIS`); each emits as
  `(function(__ktox_this_Outer) return {...} end)(self)` /
  `((__ktox_this_Outer) => ({...}))(this)`, and the members call `__ktox_this_Outer:name(...)`.
  It emitted a bare global before (nil, a ReferenceError) — the by-name capture validation saw
  only SOURCE members. Refused loudly, naming the shape: an OUTER BLOCK's receiver
  (`v.run { other.run { chooses("x") } }`), an enclosing extension's receiver from inside a block
  that rebinds `this`, an outer class's function-typed property or extension from inside an object
  expression, an inner class's or a local class's outer instance, an anonymous outer — bind the
  receiver to a local where it is in scope (`val outer = this`). A bare property READ of an outer
  member from inside an object expression keeps the by-name refusal (source members) and stays
  bare for a classpath member: read it through a local too.
- **A delegate is a `Map` by its type's supertypes** (`PropertyDelegateTarget.delegateIsMap` —
  the built-in, a class under it, a type parameter bounded by one), and **a `Delegates` factory is
  told by its descriptor** (`PropertyDelegateTarget.factory`: the standard library's
  `kotlin.properties.Delegates` owning the member, an import alias included). The four-entry FQN
  set refused `class Holder<M : Map<String, String>>(m: M) { val name: String by m }` as compiled
  code no target emits.
- **A classpath EXTENSION overload set routes by its descriptor's free face**
  (`ResolvedCallee.extensionEmission`: the receiver base and the overload suffix its declaration
  emitted under, stamped as `CALL_EXTENSION_RECEIVER_BASE`/`CALL_EXTENSION_OVERLOAD_SUFFIX` where no
  source declaration answers). The emitters' jar-extension routing admits a file's extensions
  only under `@file:KtoxLibrarySource` — the marker a published ktox library carries, the jar
  bundling its transpiled output — and appended no suffix for a classpath set, so both
  `decorate(1)` and `decorate("s")` on `fun QuestModule.decorate(Int)`/`(String)` reached the
  unsuffixed name nobody emits. Known limit: the suffix counts peers in the descriptor's own
  package, where the declaration side counts its whole source set — an overload set of one name
  and receiver split across the packages of one library is named per package here.
- **Recorded, not fixed:** the JS emitter's stdlib branches (`println`, `with`, the precondition
  family, the collection factories — `JsExpressionTranspiler.transpileFunctionCall`) key on the
  callee's spelling under the `STDLIB_ELIGIBLE` gate ahead of the frontend's callee;
  `KtElementExtensions.bindLambdaParamFromMethod` reflects over a runtime `Class` as a fallback for
  a lambda literal the frontend did not type; a member EXTENSION declared inside a class
  (`private fun String.ext()`) emits as a method of the class and is called on the receiver (the
  entry below) — declare extensions at the top level.
- **Still refused, as recorded below:** by-delegation of an overloaded member, two different members
  under one emitted name, operator overloads, a stdlib supplied as a class directory, a bare
  extension reference bound through an OUTER receiver, a local function named with a Lua keyword.

## Bare calls on every receiver, and a top-level callee's own name (2026-09)

- **A top-level callee is named by its own descriptor.** `ResolvedCallee.topLevelEmission` — the
  function's `@NativeName`, else its Kotlin name (the file-scoped one for a source declaration) —
  is what a bare call to a top-level function emits, for a source declaration and a classpath one
  alike (`KtoxAnalysis.topLevelEmissionOf`). Questkit's `fun signal(hook: String, …)` beside
  `@NativeName("signal_hook") fun signal(hook: WorldHook, …)` shipped whichever `@NativeName` the
  facade class's `getMethods()` listed first — `signal_hook` in most JVM launches — for EVERY call
  of the name from every consumer of the jar, so no item, talk or interact objective advanced in
  those builds. The by-name resolution (`KtoxResolution.resolveSymbol`'s reflected facade walk
  included) answers only for a call the frontend did not bind; a call it bound to a top-level or
  local function (`ResolvedCallee.isFree`) is a free call in every emitter, whatever the enclosing
  declaration declares under the name. The declaration side writes no overload suffix into a
  top-level name (two bodied overloads under one name are refused there), so `@NativeName` is the
  only pair a consumer meets.
- **Which `this` a bare call binds is the frontend's** (`KtoxAnalysis.implicitReceiverBindingOf`,
  stamped as `IMPLICIT_RECEIVER_BINDING`): a receiver lambda's or an extension body's own receiver
  is spelled `this.name(...)` by the lowering; the enclosing class's or object's own is left to the
  emitters, which spell it `self:` / `Object:` / `Object.` / `this.` under the descriptor's name
  (`implicitThisMemberName`, by declaration identity — a class, a named object, an anonymous
  object, and a local function's enclosing class alike); an outer receiver keeps the by-name
  route. A bare `run { }` in a class body is `this.run { }` (Kotlin's own binding), so its block
  binds `this` in both targets; a receiver function value called bare in an extension body (`fn()`
  on a `Ctx.() -> R`) passes the extension's receiver; a receiver lambda passed to a member call
  binds its leading `self` in JS as one passed to a free function did. A local function declares
  in the body it sits in, its enclosing class still its owner (`self` an upvalue in lua).
- **A bound `::p` to an extension property is the getter's free face**
  (`REFERENCE_EXTENSION_PROPERTY`), through the innermost `this` or an explicit receiver:
  `function(...) return Base_p(self) end` / `() => Base_p(this)`. A member or top-level property
  reference keeps its previous rendering.
- **The stdlib's facts, once more:** `x.invoke(…)` on a function value is the function class's own
  `invoke` (`KtoxAnalysis.invokesFunctionValue`, a `KFunction` face included); a delegate
  operator's `KProperty`/`KMutableProperty` parameter is the compiler's own classification of the
  resolved type; the `kotlin.properties` delegates are the members of the standard library's
  `ReadOnlyProperty`/`ReadWriteProperty` (`PropertyDelegateTarget.getValueIsStandardPropertyDelegate`);
  a jar callee's lambda parameter is typed by the frontend before any reflected signature walk,
  and that walk asks the raw class whether it implements `kotlin.Function`.
- **Refused loudly:** a local function named with a Lua reserved word (`fun local()` — a
  `local function` has no bracket form).
- **Still open:** a bare member call bound through an OUTER receiver — an outer class's `this` from
  an object expression is captured, the rest refused (the entry above); a member EXTENSION
  (`private fun String.ext()` declared inside a class) emits as a method of the class
  (`function Briefing:ext()`) and its call sites index the receiver (`("s"):ext()`), a nil method
  — declare extensions at the top level.

## Bare faces and stdlib facts: what the frontend decides (2026-09)

- **A bare member call's name is its descriptor's.** Inside a class, `objective(...)` bound to an
  inherited member emits `self:objective(...)` / `this.objective(...)` under `MemberEmission.name`,
  whatever `@NativeName` siblings share the Kotlin name
  (`KtExpressionTranspiler.implicitThisMemberName`, keyed on `ResolvedCallee.implicitReceiverClass`
  — the class whose `this` the frontend dispatches on, by identity). The by-name walks over the
  enclosing class's supertypes (`ownerInheritedFunctionNativeName`, the classpath matcher) answer
  only for a call the frontend did not bind. Questkit's `objective(id, kind, …)` beside
  `@NativeName("objective_spec")` and `("objective_id_spec")` shipped as
  `self:objective_id_spec(…)` from a jar consumer and `self:objective_spec(…)` from a source
  subclass; JS shipped a bare `objective(…)` for a source-inherited routed member.
- **A bare `::f` bound to an extension is bound through a receiver in scope, and only that.**
  Kotlin — K1 and K2 alike — resolves a bare `::f` to an extension `T.f` only when a `this` of
  type `T` is in scope, and the value is then BOUND (`() -> R`); with no such receiver `::f` is
  unresolved, and beside a same-named member of the enclosing class the member wins even when its
  type mismatches (a compile error, not a routing question). The lowering spells the binding as
  `this::f` (`KtoxLoweringPass.bindBareExtensionReferences`, keyed on
  `KtoxAnalysis.bareExtensionReferenceBindsInnermostThis`) and the bound-reference path renders the
  free face receiver-first (`function(...) return Base_f(self, ...) end`,
  `(..._args) => Base_N_ext_f(this, ..._args)`). A binding through an OUTER receiver — an outer
  class's `this`, an enclosing receiver block — is refused loudly at emission
  (`CallableReferenceKind.Extension`); the by-name walk handed it to the same-named member before.
- **An instance-like object's member reference forwards through the object on every face.** A bare
  `::go` inside the object, a member-imported `::go` and the explicit `Inst::go` all emit
  `function(...) return Inst:go(...) end` in lua (JS already forwarded), keyed on
  `StaticOwner.instanceLike`; the loud refusal stays the core default for a target without a
  forwarder. The bare face emitted a detached `Inst.go` before — an argument shift.
- **The stdlib's facts are the descriptors'.** `STANDARD_LIBRARY_CALLEE`, stamped in the pre-pass
  from `KtoxAnalysis.resolvesToStandardLibrary` / `infixResolvesToStandardLibrary`, replaces the
  `CLASSPATH_ORIGIN startsWith("kotlin.")` handle on the range-operator claim and the stdlib bare
  call — a call through a function value is never the stdlib's, and the normalized range skeleton
  carries the verdict (a user `infix fun Ruler.step` claimed the stdlib `step` on an `IntRange`
  before, in both targets). `isStandardLibraryOwnedReceiver` replaces the simple-name and
  package-prefix receiver test: a built-in scalar, `String`/`CharSequence`, or a runtime-owned
  classifier under the built-ins' `Iterable`/`Map`/`Iterator`/`Map.Entry` or in the stdlib's
  sequences package — which now includes the JDK's `HashMap`/`ArrayList` behind their aliases
  (`java.util.` never matched the `kotlin.collections.` prefix) and no longer a program class named
  `String` or `List`; `Any`, `Comparable` and `Array` receivers stay outside the family, as before.
  `constructsRuntimeOwnedClass` and `isRuntimeOwnedType` replace the `kotlin.`/`java.` prefixes on
  the external-data-literal and opaque safe-cast paths; a function type's `invoke` is
  `FunctionClassDescriptor` + `OperatorNameConventions.INVOKE`, not a `kotlin.Function` prefix.
  Left as it was: a program extension declared on a stdlib receiver type (`fun List<Int>.total()`)
  is marked stdlib-eligible by receiver type before the frontend's callee is read — harmless while
  the name has no stdlib lowering, wrong the day it has one.
- **Still refused, as recorded below:** by-delegation of an overloaded member, two different members
  under one name, operator overloads, a stdlib supplied as a class directory.

## A program class named `List` (or any collection factory's name) is a collection to the PSI check

`resolvesToCollectionType` keys on the constructor's NAME: `val mine = List()` on a program
`class List { fun isEmpty(): String }` classifies `mine.isEmpty()` as the stdlib's and emits
`ktox_isEmpty(mine)` / `mine.length === 0` — a boolean where the program's method should have
answered. The frontend types the receiver as the program's class; the structural escape runs
before it is asked (2026-09).

## Two lua tests called a `kotlin.math` extension as a free function

`roundToInt(x)` and `roundToLong(x)` are unresolved references in Kotlin (K1 and K2 alike:
`Double.roundToInt()` is an extension). The lowering routed them to `ktox_math` only through the
`CLASSPATH_ORIGIN startsWith("kotlin.")` carve-out on the explicit import's jar declaration; with
the stdlib verdict keyed on the frontend, an unresolvable call has no verdict and the by-name
claim stands. The tests now spell the call Kotlin resolves, `x.roundToInt()` (2026-09).

## JS: a comparison-shaped stdlib lowering inside a string concatenation loses its parentheses

`"" + xs.isEmpty() + " "` emits `"" + xs.length === 0 + " "`, which compares the concatenation
`"" + xs.length` with `0 + " "` — `false`, whatever the list. Every lowering that renders an
operator needs parentheses when it lands in an operand position (2026-09).

## `hashMapOf(…)` has no lowering in either target

`hashMapOf("k" to 5)` emits the bare name — a nil global in lua and a ReferenceError in JS — while
`mapOf`, `mutableMapOf` and `HashMap()` lower (2026-09).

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
the OUTER receiver; the lowering qualifies only the innermost block's members, so a property READ
ships bare (a nil global in lua, a ReferenceError in JS) and a member CALL bound that way is
refused loudly (the entry at the top). Each block's own members, and the enclosing class's, are
bound correctly (2026-09-04); bind the outer receiver to a local before the inner block.

## Lua: a member named with a Lua reserved word is reachable only through calls

A member FUNCTION named `or`/`then`/`end`/... emits `Row["or"] = function(self, ...)` and every
call site (`a or b`, `a.or(b)`, `a?.or(b)`) indexes it (`a["or"](a, b)`). A member PROPERTY with
such a name (`val end: Int`) still emits `self.end` / `x.end` - a syntax error - and so do the
accessor faces (`x:end()` for a getter-backed one) and method references (`x::end`). JS has no
such limit. A LOCAL named with a reserved word (`val end = tail`) emits `local end` — a syntax error the
load check catches. Found via roshandatingsim questkit's `infix fun or` (2026-09-03) and its `val end` (2026-09-04).

