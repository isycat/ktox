# ktox backlog

Known transpiler gaps, found in production use. Newest first.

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

