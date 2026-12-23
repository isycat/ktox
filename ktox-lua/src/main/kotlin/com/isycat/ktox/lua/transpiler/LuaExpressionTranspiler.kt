package com.isycat.ktox.lua.transpiler

import com.isycat.ktox.core.writtenImportDirectives
import com.isycat.ktox.core.enclosingExtensionReceiverDeclaration
import com.isycat.ktox.core.extensionReceiverBaseName
import com.isycat.ktox.core.BaseTranspilerWriter
import com.isycat.ktox.core.ThisRebinding
import com.isycat.ktox.core.rebindsThis
import com.isycat.ktox.core.thisRebinding
import com.isycat.ktox.core.thisRebindingDepth
import com.isycat.ktox.core.rejectMapViewMutation
import com.isycat.ktox.core.tupleComponentIndex
import com.isycat.ktox.core.Inline
import com.isycat.ktox.core.KtoxAnalysis
import com.isycat.ktox.core.KotlinInfix
import com.isycat.ktox.core.KotlinMetadata
import com.isycat.ktox.core.JumpKind
import com.isycat.ktox.core.KtoxLoweringPass
import com.isycat.ktox.core.KtSymbolResolver
import com.isycat.ktox.core.KtoxResolution
import com.isycat.ktox.core.boundClasspathExtension
import com.isycat.ktox.core.boundToStandardLibrary
import com.isycat.ktox.core.resultCanBeFalse
import com.isycat.ktox.core.isLocalInvokeCall
import com.isycat.ktox.core.isScopeFunctionCall
import com.isycat.ktox.core.isStdlibEligibleCall
import com.isycat.ktox.core.isUnloweredStandardLibraryCall
import com.isycat.ktox.core.isStdlibEligibleMember
import com.isycat.ktox.core.isShadowedByLocalBinding
import com.isycat.ktox.core.sourceCalleeName
import com.isycat.ktox.core.KtArgumentReorderer
import com.isycat.ktox.core.KtExpressionTranspiler
import com.isycat.ktox.core.KtoxUnsupportedException
import com.isycat.ktox.core.PropertyAccessInfo
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.asElvisWithJump
import com.isycat.ktox.core.bodyContinuesThisLoop
import com.isycat.ktox.core.extractNullSafeChain
import com.isycat.ktox.core.isDirectStatementOfContinuingLoop
import com.isycat.ktox.core.isReturnTarget
import com.isycat.ktox.core.takesImplicitIt
import com.isycat.ktox.core.isValueTail
import com.isycat.ktox.core.isJumpExpression
import com.isycat.ktox.core.referenceExtensionReceiverFqn
import com.isycat.ktox.core.destructuringLambdaArg
import com.isycat.ktox.core.hasDestructuringLambdaArg
import com.isycat.ktox.core.KtoxStringSurface
import com.isycat.ktox.core.charMember
import com.isycat.ktox.core.engineMember
import com.isycat.ktox.core.hasCharSequenceReceiver
import com.isycat.ktox.core.hasRegexReceiver
import com.isycat.ktox.core.stdlibArgument
import com.isycat.ktox.core.stdlibVarargArguments
import com.isycat.ktox.core.stringElementOp
import com.isycat.ktox.core.stringSurfaceRejection
import com.isycat.ktox.core.isFirstArgRegex
import com.isycat.ktox.core.isListConstructor
import com.isycat.ktox.core.isMapConstructor
import com.isycat.ktox.core.implementedSourceInterfaceNames
import com.isycat.ktox.core.inheritsAnything
import com.isycat.ktox.core.isEqualsOverride
import com.isycat.ktox.core.isDefinitionSuppressed
import com.isycat.ktox.core.kotlinLine
import com.isycat.ktox.core.memberAliases
import com.isycat.ktox.core.objectExpressionMemberName
import com.isycat.ktox.core.replaceReferencesWithLiteral
import com.isycat.ktox.core.resolveArrayReceiverType
import com.isycat.ktox.core.validateObjectExpressionMembers
import com.isycat.ktox.core.resolveFqn
import com.isycat.ktox.core.resolvesToSequenceType
import com.isycat.ktox.core.resolvesToMapType
import com.isycat.ktox.core.resolveLocalVariableType
import com.isycat.ktox.core.resolveNativeName
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.com.intellij.psi.PsiElement
import org.jetbrains.kotlin.com.intellij.psi.tree.IElementType
import org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.*
import com.isycat.ktox.core.findDeclaringProperty
import com.isycat.ktox.core.stripNotNullAssertions
import com.isycat.ktox.core.declaredNativeName


/** The runtime's own makers of a set, each of which marks the array it answers (ktox_markSet). */
private val MARKED_WHERE_MADE =
    Regex("""^ktox_(setOf|toSet|toMutableSet|toHashSet|toSortedSet|union|intersect|subtract|plusUnique|keys|entries)\(""")

/**
 * Converts Kotlin PSI expressions and statements to their Lua equivalents.
 *
 * All output is appended to the supplied [LuaWriter].  The [ownerClass] is the
 * simple name of the enclosing class (or `null` for top-level / static context)
 * so that `this`-references can be rendered as `self`.
 *
 * [replacements] maps Kotlin identifier names that are annotated with
 * `@ReplaceReferencesWithLiteral` to their replacement string values.
 * Any [KtNameReferenceExpression] whose name appears in this map is emitted
 * as a quoted Lua string literal instead of the bare identifier.
 */
class LuaExpressionTranspiler(
    private val writer: BaseTranspilerWriter,
    private val ownerClass: KtClassOrObject?,
    private val replacements: Map<String, String> = emptyMap(),
    /**
     * Maps Kotlin extension function name → Lua name for **primitive-receiver**
     * extensions only (e.g. `"wordCount"` → `"string_wordCount"`).
     * Class-receiver extensions are NOT in this map; they fall through to the
     * normal colon-call dispatch path.
     */
    val primitiveExtensionFunctions: Map<String, String> = emptyMap(),
    /**
     * Names of top-level object declarations (singletons) and classes that own a
     * companion object.  Method calls on these receivers use `.` (dot) syntax
     * instead of `:` (colon) syntax because there is no implicit `self` argument.
     */
    private val staticReceivers: Set<String> = emptySet(),
    /**
     * The subset of [staticReceivers] that are OBJECT singletons, matched against a receiver's TYPE
     * rather than its spelling.
     *
     * An extension on an object (`fun Timers.repeating(…)`) reaches its members through `self`, whose
     * NAME is in no set: the call emitted colon and shifted every argument by one, silently, because
     * the object's members are dot functions with no self parameter.
     */
    private val staticObjectTypes: Set<String> = emptySet(),
    /**
     * Maps Kotlin extension property name → Lua getter-function name for
     * **primitive-receiver** extension properties only
     * (e.g. `"wordCount"` → `"string_wordCount"`).
     * Class-receiver extension properties are in [classExtensionProperties].
     */
    private val extensionProperties: Map<String, String> = emptyMap(),
    /**
     * Maps Kotlin extension property name → Lua method name for top-level extension
     * properties whose receiver is a user-defined (non-primitive) class.
     * Access `receiver.kotlinName` is routed to `receiver:luaName()` (colon getter
     * call), where `luaName` honours `@NativeName` when present.
     */
    private val classExtensionProperties: Map<String, String> = emptyMap(),
    private val stdlibCallMappings: Map<String, String> = emptyMap(),
    private val stdlibReceiverMappings: Map<String, String> = emptyMap(),
    private val allFiles: List<KtFile> = emptyList(),
    internal val fileTranspiler: LuaFileTranspiler? = null,
    /** Constants legal in VALUE position (`PI` -> `ktox_math.PI`) — the only stdlib mappings a
     *  bare name reference may take. A bare reference to an imported stdlib FUNCTION is not
     *  valid Kotlin (`::name` is), so mapping functions on name references hijacked same-named
     *  LOCALS (`val min = bounds.Mins; min.x` emitted `ktox_math.min.x`). */
    private val stdlibValueMappings: Map<String, String> = emptyMap(),
) : KtExpressionTranspiler {
    /**
     * Names of the enclosing constructor's parameters to treat as BARE LOCALS rather than `self.`
     * members — set only while transpiling constructor default-value expressions and super-call
     * arguments, which run BEFORE `self` exists. A `val`/`var` ctor param is both a member and a
     * function parameter; at that point it is only the parameter, so `class C(val a, val b = a + 1)`
     * must emit `b = a + 1`, not `b = self.a + 1` (self is still the class table there). Empty in
     * every other context, where such references correctly resolve to `self.<member>`.
     */
    var constructorParamLocals: Set<String> = emptySet()

    /**
     * Whether the constructor this emitter renders has built its instance: a property initializer and an `init` block run
     * after the super constructor, where `self` is there to call a member on, with the constructor's parameters still in
     * scope ([constructorParamLocals]). False for a default value and a super-call argument, which run before it.
     */
    var constructorSelfExists: Boolean = false

    // ── Core authority hooks ──────────────────────────────────────────────────
    // These let ktox-core's default transpileName implementation handle all
    // language-agnostic decisions (@ReplaceReferencesWithLiteral, @NativeName)
    // without any duplication in this class.

    override fun getReplaceReferencesMap(): Map<String, String> =
        fileTranspiler?.replaceReferencesMap ?: replacements

    override fun getSourceFile(): KtFile? = fileTranspiler?.file

    override fun orderedArguments(call: KtCallExpression): List<KtExpression?>? =
        fileTranspiler?.let { KtArgumentReorderer.reorderArgumentsWithPlaceholders(call, it) }

    /**
     * Delegates to [KtFileTranspiler.resolveSymbol] — the single canonical PSI
     * symbol-lookup implementation shared by all language modules.
     */
    override fun resolution(): KtoxResolution? = fileTranspiler?.resolution

    /**
     * True when [expr] produces a Kotlin `String`. Structural + type-based: a string literal/template, a
     * parenthesized string, a `+` chain containing a String, a `.toString()` call, and a reference to a
     * String-typed local OR member property — the last is what a bare `$member` in a template hits.
     *
     * [nonNullOnly] gates the variable/member case: the `..`-vs-`+` concat decision accepts `String?` too
     * (`false`, the default), but dropping a `tostring()` in a template needs a NON-nullable String —
     * concatenating a runtime `nil` errors in Lua, so `String?` must keep its tostring (`true`).
     */
    fun producesString(
        expr: KtExpression?,
        nonNullOnly: Boolean = false,
    ): Boolean =
        when (val e = (expr as? KtParenthesizedExpression)?.expression ?: expr) {
            null -> false
            is KtStringTemplateExpression -> true
            // A `+` chain is read through, because its own operands are what make it a String and one of them may be
            // a shape no type is known for. Every OTHER binary is asked about by type - an elvis answering a String
            // is the ordinary one (`(name ?: "-") + count`), and answering "not a String" for it emitted lua
            // ARITHMETIC on a string.
            is KtBinaryExpression ->
                if (e.operationToken == KtTokens.PLUS) {
                    producesString(e.left, nonNullOnly) || producesString(e.right, nonNullOnly)
                } else {
                    producesStringByType(e, nonNullOnly)
                }
            is KtDotQualifiedExpression -> {
                val selector = e.selectorExpression
                (
                    selector is KtCallExpression &&
                        (selector.calleeExpression as? KtNameReferenceExpression)?.getReferencedName() == "toString"
                ) ||
                    producesStringByType(e, nonNullOnly)
            }
            is KtNameReferenceExpression -> {
                val name = e.getReferencedName()
                // The DECLARED-type paths cannot answer a nullability question: the type text they
                // read has already been cleaned, and cleaning strips the `?`. So a `String?` local
                // read as non-null, its `tostring` was dropped, and the template concatenated a
                // runtime nil — an error, from ordinary Kotlin. Only the oracle knows, and where it
                // cannot answer, keeping the `tostring` is the harmless way to be wrong.
                if (nonNullOnly) {
                    producesStringByType(e, true)
                } else {
                    stringType(e.resolveLocalVariableType(name), false) ||
                        (resolveSourceSymbol(name) as? KtProperty)?.let { stringProperty(it, false) } == true ||
                        producesStringByType(e, false)
                }
            }
            // Every shape the syntactic cases cannot name: a String-returning member call, a
            // when/if whose branches are strings. Without this, `+` on two unambiguous Strings
            // emitted lua ARITHMETIC and threw at runtime (#154).
            else -> producesStringByType(e, nonNullOnly)
        }

    /**
     * A `..` operand made concat-safe. Lua concatenates strings and numbers natively and ERRORS
     * on anything else — a Boolean operand crashed a live think ("attempt to concatenate a
     * boolean value") — so an operand the oracle POSITIVELY types as neither rides through
     * `ktox_tostring` (which also prints Kotlin-shaped nulls, enums, and collections). A NULLABLE
     * string or number rides through it too: `..` errors on nil where Kotlin prints `null`. Where
     * the oracle is silent the operand stays bare: it always did, and silence is not evidence.
     * A bare operand is still grouped when its rendering binds looser than `..` ([luaConcatOperand]).
     */
    fun concatOperand(
        expr: KtExpression?,
        rendered: String,
    ): String {
        val e = (expr as? KtParenthesizedExpression)?.expression ?: expr ?: return luaConcatOperand(rendered)
        // A FLOATING value prints as Kotlin prints one (core said which those are): lua's own `..` writes a
        // whole-valued double without its fraction, so `"" + 1.0` read "1" where Kotlin reads "1.0".
        floatingPrinterFor(e)?.let { return "$it($rendered)" }
        val fqn = KtoxAnalysis.typeFqnOf(e) ?: return luaConcatOperand(rendered)
        return if (fqn in concatSafeTypes) luaConcatOperand(rendered) else stringOf(e, rendered)
    }

    /**
     * [rendered] as Kotlin prints [expr]: a Pair or a Triple as `(a, 1)` through its tuple form — lua represents both
     * as a table like a list's, which [ktox_tostring] prints as `[a, 1]` — and everything else through
     * `ktox_tostring`.
     */
    fun stringOf(
        expr: KtExpression?,
        rendered: String,
    ): String {
        floatingPrinterFor(expr)?.let { return "$it($rendered)" }
        return stringOfTyped(expr, rendered)
    }

    /**
     * The printer for a value core stamped as FLOATING, or null when it is not one.
     *
     * A Double and a Float print by the same rule but are different numbers: Kotlin writes `1.0f / 3` as
     * "0.33333334" and the double as "0.3333333333333333", because the shortest decimal that reads back as the same
     * number depends on which precision reads it. Core's stamp names which type the value is.
     */
    private fun floatingPrinterFor(expr: KtExpression?): String? =
        when (expr?.getUserData(com.isycat.ktox.core.KtoxLoweringPass.FLOATING_STRING_FORM)) {
            null -> if (expr?.getUserData(com.isycat.ktox.core.KtoxLoweringPass.LONG_STRING_FORM) == true) "ktox_tostring_long" else null
            "Float" -> "ktox_tostring_float"
            else -> "ktox_tostring_double"
        }

    private fun stringOfTyped(
        expr: KtExpression?,
        rendered: String,
    ): String =
        when (expr?.let { KtoxAnalysis.typeFqnOf(it) }?.removeSuffix("?")) {
            "kotlin.Pair" -> "ktox_tupletostring($rendered, 2)"
            "kotlin.Triple" -> "ktox_tupletostring($rendered, 3)"
            else -> "ktox_tostring($rendered)"
        }

    /** The non-null types Lua's `..` takes natively: strings and numbers (Char lowers to a string). */
    private val concatSafeTypes =
        setOf(
            "kotlin.String", "kotlin.Char", "kotlin.Int", "kotlin.Long",
            "kotlin.Short", "kotlin.Byte", "kotlin.Float", "kotlin.Double",
        )

    /**
     * Whether [expr] is String-typed, asked of the FRONTEND and — when analysis cannot answer
     * (a lowering-synthesized node, a standalone transpile) — of the stdlib op's own fixed
     * return type, which is what makes a chained `s.substring(…).uppercase()` knowable at all.
     */
    private fun producesStringByType(
        expr: KtExpression,
        nonNullOnly: Boolean,
    ): Boolean {
        KtoxAnalysis.typeFqnOf(expr)?.let { fqn ->
            return if (nonNullOnly) fqn == "kotlin.String" else fqn.removeSuffix("?") == "kotlin.String"
        }
        val call =
            when (expr) {
                is KtDotQualifiedExpression -> expr.selectorExpression as? KtCallExpression
                is KtCallExpression -> expr
                else -> null
            } ?: return false
        val name = (call.calleeExpression as? KtNameReferenceExpression)?.getReferencedName() ?: return false
        return KotlinMetadata.STDLIB_FIXED_RETURN_TYPES[name] == "String"
    }

    /** A type string is `String` (and, when [nonNullOnly], not `String?`). */
    private fun stringType(
        type: String?,
        nonNullOnly: Boolean,
    ): Boolean = type != null && (if (nonNullOnly) type == "String" else type.removeSuffix("?") == "String")

    /** A property is String-typed via its explicit type, or (no explicit type) its initializer's type. */
    private fun stringProperty(
        prop: KtProperty,
        nonNullOnly: Boolean,
    ): Boolean {
        prop.typeReference?.typeElement?.text?.let { return stringType(it, nonNullOnly) }
        return producesString(prop.initializer, nonNullOnly)
    }

    // producesInteger (the Int/Int → ktox_idiv decision) is language-agnostic type classification and
    // lives in core's KtExpressionTranspiler; LuaBinaryExpressionTranspiler consumes it.

    /**
     * Formats a `@ReplaceReferencesWithLiteral` value as a Lua string literal: escaped, then wrapped in double quotes.
     * For example, `demo_stop` becomes `"demo_stop"`, and `say "hi"` becomes `"say \"hi\""` rather than a quote that
     * ends the literal early.
     */
    override fun renderReplacementLiteral(literal: String): String = "\"${literal.escapeLua()}\""

    /**
     * Lua-specific name rendering after core has resolved `@NativeName`.
     *
     * Applies in order:
     * 1. Lua stdlib constant remappings (e.g. `PI` → `ktox_math.PI`).
     * 2. Bare class-member access — when [resolvedName] refers to a `val`/`var` member
     *    of the enclosing class and is not shadowed by a closer local, prepends `self.`.
     * 3. Otherwise returns [resolvedName] unchanged.
     *
     * Core has already handled `@ReplaceReferencesWithLiteral` and `@NativeName` before
     * this method is called, so neither is re-checked here.
     */
    override fun transpileResolvedName(
        expression: KtNameReferenceExpression,
        resolvedName: String,
        context: TranspilerContext,
    ): String {
        val originalName = expression.getReferencedName()
        // A constructor parameter in scope (see [constructorParamLocals]) is its parameter SLOT, which the class
        // emission names from the Kotlin name: `then` is the slot `then_` there, and a bare `then` does not load.
        if (originalName in constructorParamLocals) return luaSafeLocalName(originalName, expression)
        // Lua stdlib constant remappings (e.g. PI → ktox_math.PI).
        // We intentionally check `originalName` (the Kotlin source name) rather than
        // `resolvedName` (the @NativeName-resolved name) here: stdlib mappings are keyed
        // on idiomatic Kotlin names (e.g. "PI", "E") before any annotation renames them.
        // If a declaration has both a stdlib mapping and a @NativeName, the stdlib mapping
        // takes precedence because it targets the specific Lua global/namespace form.
        // CONSTANTS only: function mappings apply at CALL sites — a bare reference named like
        // an imported stdlib function is always a local/member (valid Kotlin requires `::`).
        stdlibValueMappings[originalName]?.let { return it }
        // Bare class-member access: prepend the implicit receiver when applicable.
        // PSI walk uses the original Kotlin name to match the PSI tree, but the output
        // uses resolvedName (already @NativeName-resolved by core) so the emitted Lua
        // correctly refers to the native property name when an annotation is present.
        // A companion-object member is emitted as `ClassName.member = …` (a static table
        // field), so a bare reference inside a method must qualify with the CLASS name —
        // `self.member` would read an instance field that does not exist (nil at runtime).
        if (isBareCompanionMemberReference(expression, originalName)) {
            return "${ownerClass?.name}.$resolvedName"
        }
        if (isBareClassMemberReference(expression, originalName)) {
            return luaDot(implicitReceiver, resolvedName)
        }
        return resolvedName
    }

    /**
     * The implicit-receiver prefix for bare member access inside [ownerClass].
     *
     * For a singleton (non-companion) `object`, members are emitted as `Object.member`
     * (dot, no `self` parameter — see [LuaFunctionTranspiler]/[LuaPropertyTranspiler]), so
     * the implicit receiver is the object's own global table name rather than `self`.
     * For an instance (class) context the receiver is `self`.
     */
    private val implicitReceiver: String
        get() = staticObjectName ?: fileTranspiler?.companionScopeTable ?: "self"

    /**
     * The Lua table name for the enclosing owner when it is a singleton (non-companion)
     * `object`, or `null` for an instance (class) context where `self` is the receiver.
     */
    private val staticObjectName: String?
        get() = (ownerClass as? KtObjectDeclaration)?.takeUnless { it.isCompanion() }?.name

    /** A reified type argument's runtime descriptor (core's REIFIED_ARGUMENTS), as lua passes it. */
    private fun luaReifiedDescriptor(descriptor: com.isycat.ktox.core.ReifiedDescriptor): String =
        when (descriptor.kind) {
            "class", "interface", "param" -> descriptor.name ?: "nil"
            else -> "\"${descriptor.kind}\""
        }

    fun transpileArgs(
        e: KtCallExpression,
        context: TranspilerContext,
    ): String {
        val reified = e.getUserData(KtoxLoweringPass.REIFIED_ARGUMENTS)?.joinToString(", ") { luaReifiedDescriptor(it) }
        val plain = transpilePlainArgs(e, context)
        return if (reified.isNullOrEmpty()) plain else if (plain.isEmpty()) reified else "$reified, $plain"
    }

    private fun transpilePlainArgs(
        e: KtCallExpression,
        context: TranspilerContext,
    ): String {
        val trailingLambdas = e.lambdaArguments.mapNotNull { it.getLambdaExpression() }
        // Names + default-presence for the callee's parameters — source symbols resolve via PSI,
        // jar-classpath symbols via Kotlin metadata, so omitted defaulted slots keep their
        // positions (as explicit nils) even for classes consumed from other modules.
        val declaredParams = KtSymbolResolver.resolveParameterInfo(e, fileTranspiler!!)
        val reordered =
            KtArgumentReorderer
                .reorderArgumentsWithPlaceholders(e, fileTranspiler!!)
                .toMutableList()

        // Trailing lambdas are appended after normal arguments; placeholder-aware
        // reordering only introduces nulls for omitted parameter slots, so trailing
        // nulls at this stage represent omitted trailing-lambda parameter positions.
        var placeholdersToTrim = trailingLambdas.size
        while (placeholdersToTrim > 0) {
            if (reordered.lastOrNull() != null) break
            reordered.removeLastOrNull()
            placeholdersToTrim--
        }

        val argsWithDefaultPlaceholders =
            if (declaredParams.isEmpty()) {
                reordered
            } else {
                // Keep nil placeholders only for declared parameters that actually have defaults,
                // so omitted defaulted slots preserve call position while unrelated unmatched named
                // arguments still append as regular trailing values.
                val result = mutableListOf<KtExpression?>()
                val paramCount = declaredParams.size
                val alignedCount = minOf(paramCount, reordered.size)
                for (i in 0 until alignedCount) {
                    val arg = reordered[i]
                    // Preserve null placeholders only for parameters that declare defaults,
                    // so Lua receives an explicit nil and later positional arguments keep
                    // their correct slots.
                    if (arg != null || declaredParams.getOrNull(i)?.hasDefault == true) {
                        result.add(arg)
                    }
                }
                for (i in alignedCount until reordered.size) {
                    // Unaligned overflow entries are unmatched source arguments that must
                    // be preserved verbatim and appended after declared parameter slots.
                    result.add(reordered[i])
                }
                // TRAILING omitted slots. The aligned loop stops at the last SUPPLIED argument, so a
                // defaulted parameter at the END was dropped instead of becoming a nil — the same
                // omission the loop above deliberately preserves when it sits in the MIDDLE.
                //
                // For a transpiled callee that is invisible (its body re-applies the default on nil).
                // An extern has no body: the argument is simply gone by the time the engine sees the
                // call, and the engine is counting. ApplyDataDrivenModifier says so out loud
                // ("called with 4 arguments - expected 5"); the rest read the missing slot as nil and
                // diverge quietly (KTOX-ISSUES #208).
                //
                // A trailing lambda owns the last slot(s) and is appended after this list, so those
                // are left alone — padding them would push a nil in front of the lambda.
                for (i in reordered.size until paramCount - trailingLambdas.size) {
                    if (declaredParams[i].hasDefault != true) break
                    result.add(null)
                }
                result
            }

        return renderArguments(argsWithDefaultPlaceholders + trailingLambdas, context)
    }

    /**
     * A call's arguments in their slots, a null slot (an omitted argument) as `nil`. A constructor's superclass call
     * renders its arguments here too.
     */
    internal fun renderArguments(
        all: List<KtExpression?>,
        context: TranspilerContext,
    ): String {
        // A `*spread` argument's ELEMENTS are the arguments: a lua call cannot splice a table into its argument list,
        // and an `unpack` anywhere but last is cut to one value - so the whole list goes through ktox_spreadArgs,
        // each plain argument in a one-element table and each spread as the table it is, concatenated and unpacked.
        // Rendered as the table itself, `total(*arr)` passed ONE argument that happened to be a table (an arithmetic
        // error on the callee's first add). A plain argument's table is ktox_varargs', which holds a null as the
        // sentinel: `{nil}` is empty, and `f(null, *arr)` lost its null.
        if (all.any { isSpreadArgument(it) }) {
            return "ktox_spreadArgs(" +
                all.joinToString(", ") { arg ->
                    val rendered = transpileExpression(arg, context)
                    if (isSpreadArgument(arg)) rendered else "ktox_varargs($rendered)"
                } + ")"
        }
        return all.joinToString(", ") { transpileExpression(it, context) }
    }

    private fun isSpreadArgument(argument: KtExpression?): Boolean =
        (argument?.parent as? org.jetbrains.kotlin.psi.KtValueArgument)?.getSpreadElement() != null

    /**
     * Renders a stdlib member's arguments into a FIXED positional list, filling each slot from the
     * argument that actually occupies it — by NAME first, then by the position among the arguments
     * the call site did not name — and `nil` for every omitted one.
     *
     * This exists because the stdlib extensions have no resolvable declaration for
     * [KtArgumentReorderer] to align against ([KtSymbolResolver.resolveParameterInfo] answers empty),
     * so `transpileArgs` emits the arguments in SOURCE order. For a multi-parameter member that is a
     * named-argument bug waiting to happen, and three of them were already live:
     * `joinToString(limit = 2)` handed 2 to the SEPARATOR slot (`"32122"`), `joinToString(", ", "[",
     * "]")` handed the prefix to the TRANSFORM slot (attempt to call a string), and `windowed(size =
     * 2, partialWindows = true)` handed `true` to `step` (arithmetic on a boolean).
     *
     * [params] is the Kotlin signature in declaration order; a name prefixed with `&` takes the
     * trailing lambda. Trailing nils are trimmed, so a call site that omits everything after the
     * first slot emits no filler at all.
     */
    private fun stdlibSlottedArgs(
        call: KtCallExpression,
        params: List<String>,
        context: TranspilerContext,
    ): String {
        val trailingLambda = call.lambdaArguments.firstOrNull()?.getLambdaExpression()
        val parenthesized = call.valueArguments.filter { it !is org.jetbrains.kotlin.psi.KtLambdaArgument }
        val unnamed = parenthesized.filter { it.getArgumentName() == null }
        var unnamedCursor = 0
        // CORE's resolved slots when it has them. A NAMED argument is findable from the PSI, but a
        // positional one is not: `startsWith("AB", true)` binds `true` to `ignoreCase` while
        // `startsWith("bc", 1)` binds `1` to `startIndex`, and the two are the same shape from here.
        // Overload resolution is the frontend's job, it has already done it, and core stamped the
        // answer — which is the whole of what the String surface was missing (#235).
        if (KtoxStringSurface.hasResolvedSlots(call)) {
            val resolved =
                params.map { spec ->
                    val filling =
                        slotNames(spec).firstNotNullOfOrNull { name ->
                            call.stdlibVarargArguments(name).takeIf { it.isNotEmpty() }
                        }.orEmpty()
                    when {
                        filling.isEmpty() -> "nil"
                        filling.size == 1 -> transpileExpression(filling.single(), context)
                        // A `*spread` among them gives its elements, not itself: `split('-', *more)` packed the array
                        // into the table as one delimiter.
                        filling.any { isSpreadArgument(it) } ->
                            filling.joinToString(", ", "ktox_concatLists(", ")") {
                                val rendered = transpileExpression(it, context)
                                if (isSpreadArgument(it)) rendered else "ktox_varargs($rendered)"
                            }
                        // A vararg with several arguments becomes ONE lua table: a helper cannot take a
                        // variable-length slot in the middle of a fixed signature, and reading
                        // delimiter #2 as the NEXT parameter is exactly how `split("1", "2")` came to
                        // pass "2" as a limit.
                        else -> filling.joinToString(", ", "{", "}") { transpileExpression(it, context) }
                    }
                }.toMutableList()
            while (resolved.isNotEmpty() && resolved.last() == "nil") resolved.removeLast()
            return resolved.joinToString(", ")
        }
        val slots =
            params.map { spec ->
                val takesLambda = spec.startsWith("&")
                val name = spec.removePrefix("&")
                val named =
                    parenthesized
                        .firstOrNull { it.getArgumentName()?.asName?.identifier == name }
                        ?.getArgumentExpression()
                if (named != null) return@map transpileExpression(named, context)
                if (takesLambda) {
                    val lambda =
                        trailingLambda
                            ?: unnamed
                                .getOrNull(unnamedCursor)
                                ?.getArgumentExpression()
                                ?.takeIf { it is KtLambdaExpression }
                                ?.also { unnamedCursor++ }
                    return@map lambda?.let { transpileExpression(it, context) } ?: "nil"
                }
                val positional =
                    unnamed
                        .getOrNull(unnamedCursor)
                        ?.getArgumentExpression()
                        ?.takeIf { it !is KtLambdaExpression }
                if (positional != null) {
                    unnamedCursor++
                    transpileExpression(positional, context)
                } else {
                    "nil"
                }
            }.toMutableList()
        while (slots.isNotEmpty() && slots.last() == "nil") slots.removeLast()
        return slots.joinToString(", ")
    }

    /**
     * The FIXED signatures whose arguments must be slotted by name ([stdlibSlottedArgs]) rather than
     * emitted in source order. Keyed by the emitted helper name, so `chunked`'s two Kotlin overloads
     * both reach `ktox_chunked(t, size, step, partialWindows, transform)`.
     */
    private val slottedStdlibSignatures: Map<String, List<String>> =
        mapOf(
            "joinToString" to listOf("separator", "prefix", "postfix", "limit", "truncated", "&transform"),
            "chunked" to listOf("size", "step", "partialWindows", "&transform"),
            "windowed" to listOf("size", "step", "partialWindows", "&transform"),
        )

    /**
     * The same fixed slotting for the String surface, consulted ONLY for a char-sequence receiver.
     *
     * Every one of these has a parameter the emitter used to render POSITIONALLY into a helper slot
     * that means something else — `ignoreCase` into a startIndex, delimiter #2 into a limit, a `radix`
     * into nothing at all (#235). They cannot be merged into [slottedStdlibSignatures]: `contains`,
     * `indexOf` and `toInt` are shared names whose LIST and NUMBER overloads have different parameter
     * names, and slotting a list's `contains(element)` against `other` would empty the slot.
     */
    private val stringSlottedSignatures: Map<String, List<String>> =
        mapOf(
            "indexOf" to listOf("string|char", "startIndex", "ignoreCase"),
            "lastIndexOf" to listOf("string|char", "startIndex", "ignoreCase"),
            // Every `x|char` alternative below is a CHAR OVERLOAD whose parameter Kotlin names `char`
            // where the String overload names it `prefix`/`suffix`/`other`. A spec listing only the
            // String name leaves the char argument in no slot at all, so `s.startsWith('.')` slotted
            // `nil` and the helper answered on an absent affix.
            "startsWith" to listOf("prefix|char", "startIndex", "ignoreCase"),
            "endsWith" to listOf("suffix|char", "ignoreCase"),
            "contains" to listOf("other|char", "ignoreCase"),
            "replace" to listOf("oldValue|oldChar", "newValue|newChar", "ignoreCase"),
            "replaceFirst" to listOf("oldValue|oldChar", "newValue|newChar", "ignoreCase"),
            "split" to listOf("*delimiters", "ignoreCase", "limit"),
            "equals" to listOf("other", "ignoreCase"),
            "compareTo" to listOf("other", "ignoreCase"),
            "trim" to listOf("*chars", "&predicate"),
            "trimStart" to listOf("*chars", "&predicate"),
            "trimEnd" to listOf("*chars", "&predicate"),
            "toInt" to listOf("radix"),
            "toIntOrNull" to listOf("radix"),
            "toLong" to listOf("radix"),
            "toLongOrNull" to listOf("radix"),
            "toByte" to listOf("radix"),
            "toByteOrNull" to listOf("radix"),
            "toShort" to listOf("radix"),
            "toShortOrNull" to listOf("radix"),
            "subSequence" to listOf("startIndex", "endIndex"),
            "replaceRange" to listOf("startIndex", "endIndex", "replacement"),
            "removeRange" to listOf("startIndex", "endIndex"),
            "replaceIndentByMargin" to listOf("newIndent", "marginPrefix"),
            "indexOfAny" to listOf("*chars|strings", "startIndex", "ignoreCase"),
            "lastIndexOfAny" to listOf("*chars|strings", "startIndex", "ignoreCase"),
            // The Char overloads of the replace family name their delimiter `delimiter` too.
            "replaceAfter" to listOf("delimiter", "replacement", "missingDelimiterValue"),
            "replaceAfterLast" to listOf("delimiter", "replacement", "missingDelimiterValue"),
            "replaceBefore" to listOf("delimiter", "replacement", "missingDelimiterValue"),
            "replaceBeforeLast" to listOf("delimiter", "replacement", "missingDelimiterValue"),
            "regionMatches" to listOf("thisOffset", "other", "otherOffset", "length", "ignoreCase"),
            "findAnyOf" to listOf("strings", "startIndex", "ignoreCase"),
            "findLastAnyOf" to listOf("strings", "startIndex", "ignoreCase"),
        )

    /** The Kotlin parameter names a slot spec accepts, in preference order (`"chars|strings"`). */
    private fun slotNames(spec: String): List<String> =
        spec.removePrefix("&").removePrefix("*").split('|')

    /**
     * A `Char` member call, rendered against the one-character lua string a Kotlin Char is.
     *
     * The helper is `ktox_<member>` for everything but `code`, whose Kotlin name is a PROPERTY on one
     * side and `string.byte` on the other.
     */
    private fun charMemberCall(
        member: String,
        receiver: String,
        call: KtCallExpression,
        context: TranspilerContext,
    ): String {
        val helper = CHAR_MEMBER_HELPERS[member] ?: member
        if (!ktoxLibDefines(helper)) {
            throw KtoxUnsupportedException(
                "ktox: the Char member '$member' has no lua lowering — `${call.text.take(120)}` at " +
                    "${call.containingKtFile.name} line ${call.kotlinLine()}. A Char is a one-character " +
                    "lua string and carries no methods, so emitting the call would load fine and be a " +
                    "nil method the first time it runs. Add a ktox_$helper helper to ktox-lib.lua.",
            )
        }
        return ktoxCall(helper, receiver, transpileArgs(call, context))
    }

    /** Char members whose helper is not simply `ktox_<name>`. */
    private val CHAR_MEMBER_HELPERS = mapOf("code" to "charCode")

    /** The runtime's reader of each range bound (core's RANGE_BOUND_READ names the three). */
    private val RANGE_BOUND_HELPERS =
        mapOf(
            "first" to "ktox_rangeFirst", "start" to "ktox_rangeFirst",
            "last" to "ktox_rangeLast", "endInclusive" to "ktox_rangeLast",
            "step" to "ktox_rangeStepOf",
        )

    /** The number types whose `toInt()` keeps the low 32 bits rather than saturating. */
    private val INTEGRAL_SOURCES = setOf("Int", "Long", "Short", "Byte", "Char")

    /**
     * Names whose STRING-receiver meaning is a different helper from the collection one. (`plus` is none of them: core
     * writes a String's named `plus` as the `+` it is, through a safe call and a member reference too.)
     */
    private val STRING_RECEIVER_HELPERS =
        mapOf("get" to "charAt", "orEmpty" to "orEmptyString")

    /** The PATTERN-based helper for each String member that takes a Regex. */
    /** The options a Regex was built with (core's REGEX_VALUE), as the runtime's flags argument, or nothing. */
    private fun luaRegexFlags(call: KtCallExpression): String =
        call.getUserData(KtoxLoweringPass.REGEX_VALUE)?.takeIf { it.isNotEmpty() }?.let { ", \"$it\"" } ?: ""

    private val REGEX_HELPERS =
        mapOf(
            "replace" to "replaceRegex",
            "replaceFirst" to "replaceFirstRegex",
            "split" to "splitRegex",
            "contains" to "containsRegex",
            "containsMatchIn" to "containsRegex",
            "matches" to "matches",
        )

    /**
     * A collection op on a String receiver: the receiver exploded to its characters, the op applied,
     * and the answer put back into the shape [ElementOp.resultShape] names.
     */
    private fun renderStringElementOp(
        op: com.isycat.ktox.core.KtoxStringSurface.ElementOp,
        receiver: String,
        call: KtCallExpression,
        context: TranspilerContext,
    ): String {
        rejectUnloweredCollectionMember(call, op.name)
        val args =
            call.valueArguments.withIndex().mapNotNull { (index, argument) ->
                argument.getArgumentExpression()?.let { expr ->
                    val rendered = transpileExpression(expr, context)
                    // A char-sequence ARGUMENT is a sequence of characters too: `"ab".zip("cd")` pairs
                    // characters with characters, and a lua string cannot be indexed like the table the
                    // helper walks.
                    if (index in op.charSequenceArguments) "ktox_toCharArray($rendered)" else rendered
                }
            }.joinToString(", ")
        // The characters are a LIST, and a list's getOrElse is by index (ktox_getOrElseIndex, as for any list): the
        // map helper of the name read the characters at a raw key and called the default with no index.
        val helper = if (op.name == "getOrElse") "getOrElseIndex" else op.name
        val applied = ktoxCall(helper, "ktox_toCharArray($receiver)", args)
        return when (op.resultShape) {
            com.isycat.ktox.core.KtoxStringSurface.ResultShape.STRING -> "table.concat($applied)"
            com.isycat.ktox.core.KtoxStringSurface.ResultShape.STRING_LIST ->
                "ktox_map($applied, function(__w) return table.concat(__w) end)"
            com.isycat.ktox.core.KtoxStringSurface.ResultShape.AS_IS -> applied
        }
    }

    /**
     * The call of a sorted set's or a sorted map's factory [helper]: the elements (or the `k to v` pairs, as the
     * `{k, v}` records the map helpers take) in one table, then the comparer the call was given - the argument core
     * stamped COMPARATOR_ARGUMENT, whatever its position - and then the structural comparer [eq] where the element
     * or key has one. Trailing nils are left off.
     */
    private fun sortedFactoryCall(
        helper: String,
        call: KtCallExpression,
        eq: String?,
        context: TranspilerContext,
    ): String {
        val comparator = call.valueArguments.mapNotNull { it.getArgumentExpression() }.firstOrNull { it.getUserData(KtoxLoweringPass.COMPARATOR_ARGUMENT) == true }
        val elements =
            call.valueArguments
                .mapNotNull { it.getArgumentExpression() }
                .filter { it != comparator }
                .joinToString(", ") { argument ->
                    if (argument is KtBinaryExpression && argument.operationReference.text == "to" &&
                        argument.getUserData(KtoxLoweringPass.RESOLVED_CALLEE)?.isProgramDeclaration != true
                    ) {
                        "{${transpileExpression(argument.left, context)}, ${transpileExpression(argument.right, context)}}"
                    } else {
                        transpileExpression(argument, context)
                    }
                }
        val cmp = comparator?.let { transpileExpression(it, context) }
        val trailing =
            when {
                eq != null -> ", ${cmp ?: "nil"}, $eq"
                cmp != null -> ", $cmp"
                else -> ""
            }
        return "$helper({$elements}$trailing)"
    }

    /**
     * The arguments a `ktox_<helper>` / `seq:<helper>` call is handed: the by-name slotting for a
     * fixed multi-parameter signature, source order for everything else.
     */
    internal fun helperArgs(
        call: KtCallExpression,
        helperName: String,
        context: TranspilerContext,
    ): String {
        // `filterIsInstance<T>()`'s classifier is a REIFIED TYPE ARGUMENT, not a value argument, so it
        // has to be appended here — dropped, ktox_filterIsInstance's own `cls == nil ⇒ everything`
        // branch answered EVERY element. CORE classified what T means at runtime (#237): a class
        // RECORD is referenced so the runtime's metatable + interface-closure walk answers subtypes,
        // and a primitive travels as its KIND because a String or an Int is not a table at all.
        if (helperName in KotlinMetadata.INSTANCE_FILTERS) {
            val classifier =
                call.getUserData(KtoxLoweringPass.INSTANCE_FILTER_REIFIED)
                    ?: call.getUserData(KtoxLoweringPass.INSTANCE_FILTER_KIND)?.let { "\"$it\"" }
                    // An interface's, with the enums whose entries are values of it too (core's ENUM_IMPLEMENTORS).
                    ?: call.getUserData(KtoxLoweringPass.INSTANCE_FILTER_TABLE)?.let { table ->
                        table + call.getUserData(KtoxLoweringPass.ENUM_IMPLEMENTORS).orEmpty().joinToString("") { ", $it" }
                    }
            if (classifier != null) {
                val existing = transpileArgs(call, context)
                return if (existing.isEmpty()) classifier else "$existing, $classifier"
            }
        }
        val signature =
            slottedStdlibSignatures[helperName]
                ?: stringSlottedSignatures[helperName]?.takeIf { call.hasCharSequenceReceiver() }
        val args =
            signature
                ?.let { stdlibSlottedArgs(call, it, context) }
                ?: transpileArgs(call, context)
        // The TRAILING structural comparer, when the core gates name one for this helper — the
        // lua consumption of resolveElementComparerClass and friends. Null for scalars, strings,
        // classpath element types and every unregistered helper, so the common call is untouched.
        return withComparerArg(call, helperName, args)
    }

    /**
     * The `ktox_concatLists(...)` build for a list factory whose argument list contains a `*spread`,
     * or null when it has none and the plain table literal stands.
     *
     * `listOf(*arr)` emitted `{arr}` — a ONE-element list holding the array. Silent, and every index
     * read wrong from there. A lua table constructor cannot splice a table in, so each run of plain
     * elements becomes its own literal and the spread operands are concatenated between them.
     */
    private fun listConstructorSpreadParts(
        call: KtCallExpression,
        context: TranspilerContext,
        substitutedArg: String? = null,
    ): String? {
        val args = call.valueArguments
        if (args.none { it.getSpreadElement() != null }) return null
        val parts = mutableListOf<String>()
        val plain = mutableListOf<String>()
        fun flush() {
            if (plain.isNotEmpty()) {
                parts += "{${plain.joinToString(", ")}}"
                plain.clear()
            }
        }
        for (arg in args) {
            // A substituted argument (the caller's temp-chain local) is only ever the call's single
            // one, and re-transpiling it would evaluate the whole `?.` chain a second time.
            val rendered = substitutedArg ?: transpileExpression(arg.getArgumentExpression(), context)
            if (arg.getSpreadElement() != null) {
                flush()
                parts += rendered
            } else {
                plain += rendered
            }
        }
        flush()
        return if (parts.size == 1) "ktox_toList(${parts.single()})" else "ktox_concatLists(${parts.joinToString(", ")})"
    }

    /**
     * The entries TABLE for a map factory whose argument list contains a `*spread` — each plain
     * run's `{{k, v}, ...}` literal concatenated with the spread operands, which are already
     * arrays of the same records (a Pair renders as exactly that `{k, v}` shape). A single-part
     * spread passes through bare: ktox_mapOf/ktox_pairsToMap read their entries table without
     * mutating it.
     */
    private fun mapConstructorSpreadEntries(
        call: KtCallExpression,
        context: TranspilerContext,
    ): String {
        val parts = mutableListOf<String>()
        val plain = mutableListOf<String>()
        fun flush() {
            if (plain.isNotEmpty()) {
                parts += "{${plain.joinToString(", ")}}"
                plain.clear()
            }
        }
        for (arg in call.valueArguments) {
            val argExpression = arg.getArgumentExpression()
            if (arg.getSpreadElement() != null) {
                flush()
                parts += transpileExpression(argExpression, context)
            } else if (argExpression is KtBinaryExpression && argExpression.operationReference.text == "to" &&
                argExpression.getUserData(KtoxLoweringPass.RESOLVED_CALLEE)?.isProgramDeclaration != true
            ) {
                // The standard library's `to` builds the pair in place; a program's own infix
                // `to` is that call, rendered as the expression it is.
                plain += "{${transpileExpression(argExpression.left, context)}, " +
                    "${transpileExpression(argExpression.right, context)}}"
            } else {
                plain += transpileExpression(argExpression, context)
            }
        }
        flush()
        return if (parts.size == 1) parts.single() else "ktox_concatLists(${parts.joinToString(", ")})"
    }

    /**
     * Returns `true` when [name] refers to a `val`/`var` member property of
     * [ownerClass] that is NOT shadowed by a closer local declaration between
     * [expression] and the class boundary.
     *
     * This is extracted from the former `resolveBareClassMemberName` so that
     * [transpileResolvedName] can ask "is this a class member?" without also
     * doing name resolution (which core already handles).
     */
    private fun isBareClassMemberReference(
        expression: KtNameReferenceExpression,
        name: String,
    ): Boolean {
        // A name a LOCAL shadows is never a bare member read, whatever member the owner declares under it: core found the
        // local (the frontend's binding first), and `object : Props { override val style = style }` reads the enclosing
        // function's parameter, not the property it initializes (pocket2 PopupLayer.createChild on lua: `self.style`, nil).
        if (expression.isShadowedByLocalBinding(name)) return false
        val owner = ownerClass ?: return false
        // A constructor parameter in scope (see [constructorParamLocals]) is the parameter here, not
        // the eventual `self.<member>` — it must render bare.
        if (name in constructorParamLocals) return false
        // Confirm `name` is a val/var property of ownerClass OR of a SOURCE base class in its
        // superclass chain: an INHERITED property still lives on `self`, and the bare name is
        // a nil GLOBAL at runtime (KTOX-ISSUES #70 — this silently killed every subclass read
        // of a base-declared field: status conditions, listener registrations, ability state).
        var cls: org.jetbrains.kotlin.psi.KtClassOrObject? = owner
        val seen = mutableSetOf<org.jetbrains.kotlin.psi.KtClassOrObject>()
        var found = false
        while (cls != null && seen.add(cls)) {
            val hit =
                cls.primaryConstructorParameters.any { it.name == name && it.hasValOrVar() } ||
                    cls.body
                        ?.declarations
                        ?.filterIsInstance<KtProperty>()
                        ?.any { !it.isLocal && it.name == name } == true
            if (hit) {
                found = true
                break
            }
            // KtClassOrObject, not KtClass: an `object X : Base(...)` inherits Base's properties the
            // same way, and narrowing to KtClass stopped the walk at the object — the read of an
            // inherited property emitted a bare nil GLOBAL.
            cls =
                cls
                    .superTypeListEntries
                    .filterIsInstance<org.jetbrains.kotlin.psi.KtSuperTypeCallEntry>()
                    ?.firstOrNull()
                    ?.typeReference
                    ?.text
                    ?.substringBefore("(")
                    ?.let { resolveSourceSymbol(it) as? org.jetbrains.kotlin.psi.KtClassOrObject }
        }
        if (!found) return false
        return !isShadowedByCloserLocal(expression, name)
    }

    /**
     * Whether [name] is a member of [ownerClass]'s COMPANION object (not shadowed by a closer
     * local). Companion members live on the class's own table (`ClassName.member`), not on
     * instances — see the caller for the qualification difference.
     */
    private fun isBareCompanionMemberReference(
        expression: KtNameReferenceExpression,
        name: String,
    ): Boolean {
        val owner = ownerClass as? org.jetbrains.kotlin.psi.KtClass ?: return false
        // A ctor parameter (see [constructorParamLocals]) shadows a same-named companion member.
        if (name in constructorParamLocals) return false
        val inCompanion =
            owner.companionObjects.any { companion ->
                companion.body
                    ?.declarations
                    ?.filterIsInstance<KtProperty>()
                    ?.any { !it.isLocal && it.name == name } == true
            }
        if (!inCompanion) return false
        return !isShadowedByCloserLocal(expression, name)
    }

    /**
     * Returns `true` when a binding of [name] (local `val`/`var`, destructuring entry,
     * function/lambda parameter, local function, loop variable or catch parameter) appears
     * between [expression] and the enclosing [ownerClass] boundary, meaning the reference
     * resolves to that closer local rather than to a member of [ownerClass].
     */
    private fun isShadowedByCloserLocal(
        expression: KtExpression,
        name: String,
    ): Boolean {
        var current: PsiElement? = expression.parent
        while (current != null && current !== ownerClass) {
            when (current) {
                is KtBlockExpression -> {
                    for (stmt in current.statements) {
                        if (stmt.textOffset >= expression.textOffset) break
                        // A `val x = <init>` does not shadow references WITHIN its own initializer (`val x = x`
                        // reads the outer x), only references after it. Skip when the expression is inside stmt.
                        if (stmt is KtProperty && stmt.name == name &&
                            !stmt.textRange.contains(expression.textOffset)
                        ) {
                            return true
                        }
                        if (stmt is KtNamedFunction && stmt.name == name) return true
                        if (stmt is KtDestructuringDeclaration) {
                            if (stmt.entries.any { it.name == name }) return true
                        }
                    }
                }

                is KtNamedFunction -> {
                    if (current.valueParameters.any { it.name == name }) return true
                }

                is KtFunctionLiteral -> {
                    if (current.valueParameters.any { it.name == name }) return true
                }

                is KtForExpression -> {
                    val loop = current.loopParameter
                    if (loop?.name == name) return true
                    if (loop?.destructuringDeclaration?.entries?.any { it.name == name } == true) return true
                }

                is KtCatchClause -> {
                    if (current.catchParameter?.name == name) return true
                }
            }
            current = current.parent
        }
        return false
    }

    /**
     * When inside a singleton `object`, a bare call to one of the object's own member
     * functions must be qualified with the object's table name: object methods are emitted
     * as `Object.method(...)` (dot, no `self`), so an unqualified `method(...)` would resolve
     * to a non-existent global.  Returns the object's table name when [callee] names such a
     * member function (and is not shadowed by a closer local), or `null` otherwise.
     */
    private fun staticObjectMethodReceiver(
        callee: KtNameReferenceExpression,
        name: String,
    ): String? {
        val objName = staticObjectName ?: return null
        val declaresFunction =
            ownerClass?.body
                ?.declarations
                ?.filterIsInstance<KtNamedFunction>()
                ?.any { it.name == name } == true
        if (!declaresFunction) return null
        if (isShadowedByCloserLocal(callee, name)) return null
        return objName
    }

    // ── Legacy private helpers (still used by transpileDot / transpileSafeDot) ─
    val operatorOverloadClasses: Map<String, Set<String>>
        get() = fileTranspiler?.operatorOverloadClasses ?: emptyMap()

    /**
     * Picks the extension declaration a call/read of [name] on [receiverExpr] dispatches to when
     * the name is visible on SEVERAL receiver types with different emitted forms
     * (pocket2 KTOX-ISSUES #16) — by the receiver's inferred base type.
     *
     * Returns null (→ normal member dispatch) when the receiver's inferred type matches no
     * candidate, or when the type can't be inferred but the name also exists as a source class
     * MEMBER (member dispatch is then the plausible reading). Throws loudly when the name is
     * extension-only and the receiver can't be typed — silently picking a candidate (or degrading
     * to a colon call on a primitive) would be wrong output.
     */
    private fun resolveAmbiguousExtension(
        name: String,
        candidates: List<LuaExtensionCandidate>,
        receiverExpr: KtExpression,
        site: KtElement,
    ): LuaExtensionCandidate? {
        // Core's arbitration names the receiver where it ran (the frontend typed it — an
        // arithmetic result, a call's value — where no spelling-based rule below can): trust it.
        (site as? KtCallExpression)?.getUserData(KtoxLoweringPass.CALL_EXTENSION_RECEIVER_BASE)?.let { stamped ->
            candidates.filter { it.receiverBaseType == stamped }.distinct().singleOrNull()?.let { return it }
        }
        val base = inferredReceiverBaseType(receiverExpr)
        if (base != null) {
            return candidates.filter { it.receiverBaseType == base }.distinct().singleOrNull()
        }
        if (someSourceClassDeclaresMember(name)) return null
        throw KtoxUnsupportedException.forAmbiguousExtension(site, name, candidates.map { "${it.receiverBaseType}.$name" })
    }

    /**
     * True unless [funcName] is a CLASS-LITERAL-GATED extension (a lib KClass overload
     * sharing a native member's name) called WITHOUT a KClass argument — such a call is
     * the native string member's and must keep member dispatch (the extension body would
     * read `.simpleName` off a plain string). A KClass argument is proven by a `::class`
     * literal OR a resolved kotlin.reflect.KClass type — a KClass-typed local/param/call
     * result selects the overload exactly like the literal does (#126).
     */
    private fun classLiteralGatePasses(
        funcName: String,
        call: KtCallExpression,
    ): Boolean {
        if (fileTranspiler?.classLiteralGatedExtensionFunctions?.contains(funcName) != true) return true
        return com.isycat.ktox.core.KtoxResolution.callProvesKClassArgument(call.valueArguments)
    }

    /**
     * The SOURCE enum class name of [receiverExpr]'s static type, or null when the receiver
     * isn't a resolvable source enum. Tries the cheap local/param inference first, then the
     * K1 oracle for arbitrary expressions.
     */
    /**
     * The LUA runtime type of a SOURCE value class's single underlying property, or null when
     * [typeName] is not a resolvable source value class (or its underlying type has no direct
     * lua runtime type). Drives value-class `is` discrimination (#132 sealed unions).
     */
    private fun valueClassUnderlyingLuaType(typeName: String): String? {
        val cls = resolveSourceSymbol(typeName) as? org.jetbrains.kotlin.psi.KtClass ?: return null
        if (!cls.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.VALUE_KEYWORD)) return null
        val underlying =
            cls.primaryConstructor
                ?.valueParameters
                ?.singleOrNull()
                ?.typeReference
                ?.text
                ?.substringBefore('<')
                ?.trimEnd('?')
                ?.trim() ?: return null
        return KOTLIN_TYPE_TO_LUA_TYPE[underlying]
    }

    /** True when source enum [enumName] declares `val [propName]` in its primary constructor. */
    private fun enumDeclaresCtorProperty(enumName: String, propName: String): Boolean {
        val cls = resolveSourceSymbol(enumName) as? org.jetbrains.kotlin.psi.KtClass ?: return false
        return cls.isEnum() &&
            cls.primaryConstructor?.valueParameters?.any { it.hasValOrVar() && it.name == propName } == true
    }

    /**
     * The enum a receiver's value belongs to, by simple name.
     *
     * Core's answer first ([KtoxLoweringPass.ENUM_IDENTITY_READ], stamped on the READ): it holds for an enum that
     * arrives in a JAR as readily as for one in this source set, and the two must emit the same thing - a consumer's
     * shared module is source in its own build and a jar in every other. The source walk below stays for the reads
     * core does not stamp.
     */
    private fun enumClassOfRead(
        read: KtExpression,
        receiverExpr: KtExpression,
    ): String? = read.getUserData(com.isycat.ktox.core.KtoxLoweringPass.ENUM_IDENTITY_READ) ?: resolvedEnumClassOf(receiverExpr)

    private fun resolvedEnumClassOf(receiverExpr: KtExpression): String? {
        val base =
            inferredReceiverBaseType(receiverExpr)
                ?: com.isycat.ktox.core.KtoxAnalysis
                    .typeFqnOf(receiverExpr)
                    ?.removeSuffix("?")
                    ?.substringAfterLast('.')
                ?: return null
        val cls = resolveSourceSymbol(base) as? org.jetbrains.kotlin.psi.KtClass ?: return null
        return if (cls.isEnum()) cls.name else null
    }

    /**
     * True when [name] on [receiverExpr] must stay a MEMBER access: the receiver's inferred
     * SOURCE type itself declares a property/function named [name], so a same-named top-level
     * extension (routed by simple name) must not hijack the read (pocket2 #95:
     * `event.entity.entity` — the request's FIELD `entity` was rewritten to
     * `EntityIndex_entity(event)`, feeding the wire TABLE to EntIndexToHScript).
     */
    /**
     * The declared value/element simple type of a local initialized by indexing a
     * CROSS-FILE top-level collection (`val cfg = UnitConfig[k]!!` with UnitConfig
     * declared elsewhere) — resolved through the PROJECT-WIDE symbol index, which the
     * same-file inference walk cannot reach (#167).
     */
    private fun crossFileIndexedLocalType(ref: KtNameReferenceExpression): String? {
        val prop = findDeclaringProperty(ref, ref.getReferencedName()) ?: return null
        if (prop.typeReference != null) return null
        val access = stripNotNullAssertions(prop.initializer) as? KtArrayAccessExpression ?: return null
        val arrayName = (access.arrayExpression as? KtNameReferenceExpression)?.getReferencedName() ?: return null
        val decl = resolveSourceSymbol(arrayName) as? KtProperty ?: return null
        val typeText = decl.typeReference?.text ?: return null
        val inner = typeText.substringAfter('<', "").substringBeforeLast('>', "").trim()
        if (inner.isEmpty()) return null
        // Map<K, V> → V; List<T> → T: the LAST top-level generic argument either way.
        var depth = 0
        var lastStart = 0
        inner.forEachIndexed { i, c ->
            when (c) {
                '<' -> depth++
                '>' -> depth--
                ',' -> if (depth == 0) lastStart = i + 1
            }
        }
        return inner.substring(lastStart).trim().substringBefore('<').trimEnd('?').trim()
            .takeIf { it.isNotEmpty() && it.first().isUpperCase() }
    }

    /**
     * Whether some SOURCE class declares [name] as a plain member — the shape that makes an
     * unattributable receiver too dangerous to route by name.
     */
    private fun someSourceClassDeclaresMember(name: String): Boolean =
        fileTranspiler
            ?.resolveSymbols(name)
            .orEmpty()
            .any { decl ->
                decl is org.jetbrains.kotlin.psi.KtCallableDeclaration &&
                    decl.receiverTypeReference == null &&
                    decl.parent?.parent is KtClassOrObject
            }

    /**
     * Whether a name-routed extension property must stand down for this receiver: its type cannot
     * be attributed AND some source class declares the name as a plain member.
     *
     * The ambiguous path has refused this since #16 — several candidates and no way to choose is
     * an obvious refusal. ONE candidate is not obviously safer: it still routes on the NAME alone,
     * so an import carried for a legitimate use elsewhere in the file rewrote an unrelated data
     * class's field read into an engine call, and the crash landed a frame away from anything
     * that mentions the extension.
     */
    private fun untypedReceiverClaimedElsewhere(
        receiverExpr: KtExpression,
        name: String,
    ): Boolean = inferredReceiverBaseType(receiverExpr) == null && someSourceClassDeclaresMember(name)

    private fun receiverMemberShadowsExtension(
        receiverExpr: KtExpression,
        name: String,
        compiledProperty: Boolean = false,
    ): Boolean {
        val base = inferredReceiverBaseType(receiverExpr) ?: return false
        // A COMPILED receiver type has no source symbol to walk, and answering "no member" for one
        // let a same-named extension hijack a jar class's own PROPERTY read — a wire-parameter
        // class's `item` rode an unrelated `val Unit.item` extension and called an engine getter on
        // a plain table. Asked only for property reads: call sites route by their own rules (the
        // class-literal gate), and a property question answered about a method name is noise.
        if (compiledProperty) {
            resolution()?.let { r ->
                val fqn = getSourceFile()?.let { f -> r.resolveFqn(base, f) } ?: base
                if (r.receiverTypeDeclaresProperty(fqn, name)) return true
            }
        }
        // The walk covers the SOURCE superclass chain: an INHERITED member shadows the
        // extension exactly like an own member (#167: PocketUnitFullConfiguration inherits
        // `types` — the own-declarations-only check let `val PocketUnit.types` hijack the
        // config field read and call FindAllModifiers on a plain data table).
        var cls = resolveSourceSymbol(base) as? KtClassOrObject ?: return false
        val seen = mutableSetOf<String>()
        while (true) {
            if (cls.primaryConstructor?.valueParameters?.any { it.hasValOrVar() && it.name == name } == true ||
                cls.body?.declarations?.any { (it as? org.jetbrains.kotlin.psi.KtCallableDeclaration)?.name == name } == true
            ) {
                return true
            }
            cls = cls.superTypeListEntries
                .mapNotNull { it.typeReference?.text?.substringBefore('<')?.substringBefore('(')?.trim() }
                .firstNotNullOfOrNull { superName ->
                    if (!seen.add(superName)) return@firstNotNullOfOrNull null
                    resolveSourceSymbol(superName) as? KtClassOrObject
                } ?: return false
        }
    }

    /**
     * The receiver's base type name (generics/nullability/package stripped) when statically
     * knowable: a typed local/param/member, a string/char/number/boolean literal, or `this`.
     */
    private fun inferredReceiverBaseType(receiverExpr: KtExpression): String? {
        val raw =
            when (receiverExpr) {
                is KtNameReferenceExpression ->
                    receiverExpr.resolveLocalVariableType(receiverExpr.getReferencedName())
                        // A local indexing a CROSS-FILE top-level collection
                        // (`val cfg = UnitConfig[k]!!`, UnitConfig declared in another file):
                        // the same-file inference misses it, and an untyped receiver let a
                        // same-named name-routed extension hijack its member reads (#167).
                        ?: crossFileIndexedLocalType(receiverExpr)
                        // A STATIC receiver (`UI.error(...)`): the object IS the type, and
                        // its own members must shadow same-named extensions — the untyped
                        // fallthrough routed `UI.error(id, msg)` to the PlayerID extension
                        // free-face with the OBJECT in the receiver slot (pocket2 #107).
                        ?: (resolveSourceSymbol(receiverExpr.getReferencedName()) as? KtClassOrObject)
                            ?.name
                is KtStringTemplateExpression -> "String"
                // `this` inside a TOP-LEVEL extension is the EXTENSION RECEIVER — there is no owner
                // class to fall back to, and answering null made every same-named extension on it
                // ambiguous at a site whose type is perfectly well known.
                is KtThisExpression ->
                    enclosingExtensionReceiverDeclaration(receiverExpr)?.extensionReceiverBaseName()
                        ?: ownerClass?.name
                is KtConstantExpression -> {
                    val text = receiverExpr.text
                    when {
                        text == "true" || text == "false" -> "Boolean"
                        // (A hex INTEGER may end in F: `0xFF` is an Int.)
                        text.startsWith("0x", ignoreCase = true) -> if (text.endsWith("L")) "Long" else "Int"
                        text.endsWith("f") || text.endsWith("F") -> "Float"
                        text.contains('.') -> "Double"
                        text.endsWith("L") -> "Long"
                        text.toLongOrNull() != null -> "Int"
                        else -> null
                    }
                }
                else -> null
            } ?: return null
        return raw.substringBefore('<').substringBefore('?').trim().substringAfterLast('.')
    }

    companion object {
        /**
         * Receiver types whose `[]` index access is 0-based in Kotlin and must be converted to Lua's
         * 1-based tables (`xs[i]` → `xs[i + 1]`). Maps are excluded (keys are used verbatim) and so are
         * unresolved receivers, to avoid corrupting non-list indexing.
         */
        val LIST_INDEX_TYPES: Set<String> =
            setOf(
                "List", "MutableList", "ArrayList",
                "Array", "IntArray", "LongArray", "FloatArray", "DoubleArray",
                "ByteArray", "ShortArray", "BooleanArray", "CharArray",
            )

        /**
         * Lua binary metamethods → their operator.  When core resolves a call's `@NativeName` to
         * one of these (e.g. `@NativeName("__add")`), ktox-lua renders the operator rather than a
         * `:__add()` call — a Lua metamethod is only invokable via its operator.  This is Lua's
         * *rendering* of the core-resolved native name (not a second @NativeName resolver).
         */
        val METAMETHOD_BINARY_OPERATORS: Map<String, String> =
            mapOf(
                "__add" to "+",
                "__sub" to "-",
                "__mul" to "*",
                "__div" to "/",
                "__mod" to "%",
                "__pow" to "^",
                "__concat" to "..",
                "__eq" to "==",
                "__lt" to "<",
                "__le" to "<=",
            )

        /** Lua unary metamethods → their prefix operator (rendered from the core-resolved name). */
        val METAMETHOD_UNARY_OPERATORS: Map<String, String> =
            mapOf(
                "__unm" to "-",
                "__len" to "#",
            )

        /**
         * Maps kotlin.math constant names to their ktox_math Lua equivalents.
         */
        val KOTLIN_MATH_CONSTANTS: Map<String, String> =
            mapOf(
                "PI" to "ktox_math.PI",
                "E" to "ktox_math.E",
                "INF" to "ktox_math.INF",
                "NaN" to "ktox_math.NaN",
            )

        /**
         * Maps Kotlin standard library collection functions to their Lua `ktox_map*`
         * helper equivalents when used with a destructuring lambda (e.g. `{ (k, v) -> ... }`).
         *
         * Standard Kotlin `forEach`, `filter`, etc. on a `Map` iterate over `Entry` objects.
         * In Lua, it is more efficient to iterate using `pairs()` which yields key and value
         * directly. These helpers bridge that gap.
         *
         * Example: `scores.forEach { (k, v) -> ... }` -> `ktox_mapForEach(scores, function(k, v) ... end)`
         */
        /**
         * Stamped on a DESTRUCTURED lambda whose call routed to a LIST helper (a
         * `List<Pair>`-typed receiver, #91): the element arrives as ONE record argument, so
         * the emitter unpacks it positionally (`local k = __ktox_e[1] …`) instead of
         * expanding the entries into the (k, v) parameter list the map helpers deliver.
         */
        val LIST_DESTRUCTURED_LAMBDA: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.lua.listDestructuredLambda")

        /**
         * Stamped instead of [LIST_DESTRUCTURED_LAMBDA] when the list-routed receiver was
         * wrapped in `ktox_entries(...)` (#91): those elements are NAMED `{key, value}`
         * records, so `(k, v)` unpacks `.key`/`.value`, not `[1]`/`[2]`.
         */
        val ENTRY_RECORD_DESTRUCTURED_LAMBDA: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.lua.entryRecordDestructuredLambda")

        val MAP_ENTRY_ROUTING: Map<String, String> =
            mapOf(
                "forEach" to "mapForEach",
                "filter" to "mapFilter",
                "map" to "mapTransform",
                "flatMap" to "mapFlatMap",
                "any" to "mapAny",
                "all" to "mapAll",
                "none" to "mapNone",
                "count" to "mapCount",
            )

        /**
         * The `ktox_` helpers whose callback is invoked with TWO arguments (key, value) — a
         * destructured lambda parameter maps straight onto their parameter list.
         *
         * EVERY other helper hands its callback ONE element, so a destructured parameter there has
         * to unpack that element instead. Keying this off [MAP_ENTRY_ROUTING] alone was #219: the
         * eight names with a map variant were handled and `find`/`firstOrNull`/`sumOf`/… were not,
         * so `entries.find { (_, v) -> … }` emitted `function(_, v)` against a one-argument
         * callback and `v` was always nil. Verified against ktox-lib.lua's own call sites.
         */
        /**
         * `mapValues`/`mapKeys` are deliberately ABSENT: Kotlin hands those lambdas a `Map.Entry`, so
         * their helpers take ONE entry record (`ktox_entryRecord`) and a destructured `(k, v)` unpacks
         * that record. While they were listed here the two-argument contract disagreed with the
         * one-parameter lambda the emitter renders for `{ it.value * 2 }` — `it` bound to the KEY, and
         * a map of all-nil values in Lua IS an empty map.
         */
        val TWO_ARG_CALLBACK_HELPERS: Set<String> = MAP_ENTRY_ROUTING.values.toSet()

        /**
         * The map→MAP ops routed by their ENTRY-lambda spelling. `Map.filter` answers a Map in
         * Kotlin, so `m.filter { it.value > 0 }` may not take the entry-ARRAY route the scalar and
         * list-producing ops take — it would answer a list where the caller indexes by key.
         */
        val MAP_FILTER_ENTRY_ROUTING: Map<String, String> =
            mapOf("filter" to "mapFilterEntry", "filterNot" to "mapFilterNotEntry")

        /**
         * Property names that map to a built-in Lua table-access function
         * `ktox_PROP(receiver)`.  The Lua function name is the property name
         * itself, lower-cased (already lower-case for all entries here).
         */
        val KTOX_TABLE_PROPERTIES: Set<String> = setOf("keys", "values", "entries")

        /**
         * Maps Kotlin primitive type names (as they appear in `is` / `when is` checks)
         * to the Lua `type()` string they correspond to.
         *
         * Types absent from this map fall back to a `true --[[ is TYPE ]]` stub.
         * To add support for a new type mapping, add an entry here.
         */
        /** The integral types, whose `is` asks for a whole number. */
        val INTEGRAL_IS_TYPES: Set<String> = setOf("Int", "Long", "Short", "Byte")

        /** The map types an `is` check tells apart by the ordered map's sidecar ([luaIsCheck]). */
        val LUA_MAP_TYPES: Set<String> = KotlinMetadata.MAP_TYPE_NAMES

        val KOTLIN_TYPE_TO_LUA_TYPE: Map<String, String> =
            mapOf(
                "String" to "string",
                "Int" to "number",
                "Long" to "number",
                "Short" to "number",
                "Byte" to "number",
                "Float" to "number",
                "Double" to "number",
                "Number" to "number",
                "Boolean" to "boolean",
            )
    }

    /**
     * Returns the Kotlin class or object that owns this transpiler.
     */
    override fun getOwnerClass(): KtClassOrObject? = ownerClass

    /** True when [receiverExpr]'s type is `KClass` (so `.simpleName` reads the injected class-name field). */
    private fun isKClassReceiver(receiverExpr: KtExpression?): Boolean {
        val typeText =
            (receiverExpr as? KtNameReferenceExpression)?.let {
                it.resolveLocalVariableType(it.getReferencedName())
            } ?: getReceiverFqn(receiverExpr)
        val simple =
            typeText
                ?.substringBefore("<")
                ?.trimEnd('?')
                ?.substringAfterLast('.')
                ?.trim()
        return simple == "KClass"
    }

    /**
     * Returns the writer for the transpiler.
     */
    override fun getTranspilerWriter(): BaseTranspilerWriter = writer

    // -------------------------------------------------------------------------
    // Qualified property assignment hooks (core calls these when LHS is a
    // dot-qualified property whose setter is a function call).
    // -------------------------------------------------------------------------

    /**
     * Emits a Lua setter call for `qualified.property = rhs`.
     * Example: `hero.health = 200`  →  `hero:SetHealth(200)`
     */
    override fun transpileQualifiedPropertyAssignment(
        qualified: KtQualifiedExpression,
        setter: PropertyAccessInfo,
        rhs: KtExpression,
        context: TranspilerContext,
    ): String {
        val receiver = asExpression(qualified.receiverExpression, context)
        val rhsStr = asExpression(rhs, context)
        // A FREE face takes the receiver as its first ARGUMENT: an extension setter is not on the
        // receiver's table, and colon-dispatching it indexes an engine handle for a nil field.
        val write =
            if (setter.isFreeFunction) "${setter.name}($receiver, $rhsStr)" else "$receiver:${setter.name}($rhsStr)"
        return if (qualified is KtSafeQualifiedExpression) {
            "$receiver ~= nil and $write or nil"
        } else {
            write
        }
    }

    /**
     * Lua null-guarded write for a safe-qualified assignment (`a?.b = c`): an `if … then … end`
     * statement, with `:` for a setter call (self) and `.` for a plain field write, and `~= nil` for the
     * guard. See [emitGuardedQualifiedAssignment].
     */
    /** Lua's binding block: `do local x = v <body> end`, a statement with a scope of its own. */
    override fun emitBoundStatement(
        name: String,
        value: String,
        body: String,
    ): String = "do local $name = $value $body end"

    override fun emitGuardedQualifiedAssignment(
        receiver: String,
        writeAccess: PropertyAccessInfo,
        newValue: String,
        context: TranspilerContext,
    ): String {
        val write =
            when {
                writeAccess.isFreeFunction -> "${writeAccess.name}($receiver, $newValue)"
                writeAccess.isFunctionCall -> luaMethodCall(receiver, writeAccess.name, newValue)
                else -> "${luaDot(receiver, writeAccess.name)} = $newValue"
            }
        return "if $receiver ~= nil then $write end"
    }

    /**
     * Emits a Lua read–modify–write setter call for `qualified.property OP= rhs`.
     * Example: `hero.health += 25`  →  `hero:SetHealth(ktox_plusAssign(hero:GetHealth(), 25))`
     */
    override fun transpileCompoundAssignWithSetter(
        qualified: KtQualifiedExpression,
        getter: PropertyAccessInfo,
        setter: PropertyAccessInfo,
        rhs: KtExpression,
        token: IElementType,
        context: TranspilerContext,
    ): String {
        val receiver = asExpression(qualified.receiverExpression, context)
        val getterExpr =
            when {
                getter.isFreeFunction -> "${getter.name}($receiver)"
                getter.isFunctionCall -> luaMethodCall(receiver, getter.name, "")
                else -> luaDot(receiver, getter.name)
            }
        val newVal = computeCompoundAssignNewValue(getterExpr, rhs, token, context)
        val write =
            if (setter.isFreeFunction) "${setter.name}($receiver, $newVal)" else "$receiver:${setter.name}($newVal)"
        return if (qualified is KtSafeQualifiedExpression) {
            "$receiver ~= nil and $write or nil"
        } else {
            write
        }
    }

    /** Whether both operands of the compound assignment [rhs] is the right side of are integers. */
    private fun compoundOperandsAreIntegers(rhs: KtExpression): Boolean {
        val compound = rhs.parent as? KtBinaryExpression ?: return false
        return producesInteger(compound.left) && producesInteger(rhs)
    }

    /**
     * Lua-specific compound-assign new-value computation.
     *
     * Overrides the core default to handle Lua's string concatenation (`..`),
     * `ktox_mapPlus` for map `+=`, and `ktox_plus` for list `+=`.
     */
    override fun computeCompoundAssignNewValue(
        getterExpr: String,
        rhs: KtExpression,
        token: IElementType,
        context: TranspilerContext,
    ): String {
        val rhsStr = asExpression(rhs, context)
        return when (token) {
            KtTokens.PLUSEQ -> when {
                rhs is KtBinaryExpression && rhs.operationReference.text == KotlinInfix.TO ->
                    "ktox_mapPlus($getterExpr, $rhsStr)"
                rhs.isMapConstructor -> "ktox_mapPlus($getterExpr, $rhsStr)"
                rhs.isListConstructor -> "ktox_plus($getterExpr, $rhsStr)"
                rhs is KtStringTemplateExpression -> "$getterExpr .. $rhsStr"
                else -> "$getterExpr + $rhsStr"
            }
            KtTokens.MINUSEQ -> "$getterExpr - $rhsStr"
            KtTokens.MULTEQ -> "$getterExpr * $rhsStr"
            // Kotlin's `/` of two integers truncates and its `%` takes the dividend's sign; lua's `/` is a double's and
            // its `%` floors. An accessor property's compound assignment wrote them native, so `p.hp /= 2` stored 2.5
            // and `p.hp %= 3` of -4 stored 2 where Kotlin stores -1 - the same helpers as a plain one's.
            KtTokens.DIVEQ ->
                if (compoundOperandsAreIntegers(rhs)) "ktox_idiv($getterExpr, $rhsStr)" else "$getterExpr / $rhsStr"
            KtTokens.PERCEQ ->
                if (compoundOperandsAreIntegers(rhs)) "ktox_irem($getterExpr, $rhsStr)" else "ktox_rem($getterExpr, $rhsStr)"
            else -> "$getterExpr ${token.toString().removeSuffix("=")} $rhsStr"
        }
    }

    /**
     * Emits a Lua getter call for a bare property read with `@get:NativeName`.
     * Example: `acceptsfocus` (in class body)  →  `self:BAcceptsFocus()`
     */
    override fun transpileBarePropertyFunctionRead(
        expression: KtNameReferenceExpression,
        access: PropertyAccessInfo,
        context: TranspilerContext,
    ): String {
        // In a constructor default / super-arg (see [constructorParamLocals]), a getter-backed ctor
        // param is simply the bare parameter value — `self` does not exist yet to call the getter on.
        if (expression.getReferencedName() in constructorParamLocals) {
            return luaSafeLocalName(expression.getReferencedName(), expression)
        }
        rejectSelfBeforeSelf(expression)
        return "${bareAccessorReceiver()}${access.name}()"
    }

    /** A companion's or an object's accessor on its table (core's static-owner routing). */
    override fun transpileStaticPropertyFunctionRead(
        owner: org.jetbrains.kotlin.psi.KtObjectDeclaration,
        expression: KtNameReferenceExpression,
        access: PropertyAccessInfo,
        context: TranspilerContext,
    ): String = luaStaticOwnerCall(owner, access.name, "")

    override fun transpileStaticPropertyFunctionAssignment(
        owner: org.jetbrains.kotlin.psi.KtObjectDeclaration,
        leftExpr: KtNameReferenceExpression,
        setter: PropertyAccessInfo,
        rhsStr: String,
        context: TranspilerContext,
    ): String = luaStaticOwnerCall(owner, setter.name, rhsStr)

    /**
     * The call of [name] on [owner]'s table: a companion's is its class's table, dot-called; an object's is its own, dot-called
     * unless it is instance-like (one with a supertype, #152), whose members take a colon.
     */
    private fun luaStaticOwnerCall(
        owner: org.jetbrains.kotlin.psi.KtObjectDeclaration,
        name: String,
        args: String,
    ): String {
        val table = (if (owner.isCompanion()) (owner.parent?.parent as? org.jetbrains.kotlin.psi.KtClass)?.name else owner.name) ?: return "$name($args)"
        return if (!owner.isCompanion() && owner.superTypeListEntries.isNotEmpty()) {
            luaMethodCall(table, name, args)
        } else {
            "${luaDot(table, name)}($args)"
        }
    }

    /**
     * The receiver prefix for a bare accessor call on the implicit owner. Inside a CLASS it is
     * `self:` (captured as an upvalue in nested lambdas). Inside a singleton OBJECT there is no
     * `self` — accessors live on the object's table, dot for a plain object, colon for an
     * instance-like one (the def-side #152 keying) — #159: the hardcoded `self:` was a nil
     * global in dot-static members, so `state = x` inside an object died at runtime.
     */
    private fun bareAccessorReceiver(): String {
        // An ANONYMOUS object (an object EXPRESSION) is an INSTANCE, not a global singleton: it
        // has no table name to qualify with, and the template rendered the literal text `null:`.
        val obj =
            (ownerClass as? KtObjectDeclaration)
                ?.takeUnless { it.isCompanion() || it.name == null } ?: return "self:"
        val sep = if (obj.superTypeListEntries.isEmpty()) "." else ":"
        return "${obj.name}$sep"
    }

    /**
     * A constructor default value / super-call argument runs BEFORE `self` exists, so it must not
     * reference an instance member (a `@get:NativeName` getter that is not itself a bare ctor param,
     * or a member-function call): the emitted `self:…` would run on the class table, not the instance,
     * and crash at load. Bare sibling ctor params, companion members, and top-level/global references
     * are all fine. Reject the rest LOUDLY rather than emit self-before-self Lua. No-op in every other
     * context ([constructorParamLocals] is empty there), and once the instance is built ([constructorSelfExists]).
     */
    private fun rejectSelfBeforeSelf(element: org.jetbrains.kotlin.psi.KtElement) {
        if (constructorParamLocals.isEmpty() || constructorSelfExists) return
        throw KtoxUnsupportedException(
            "ktox (Lua): a constructor default value or super-call argument cannot reference an " +
                "instance member (`self` does not exist yet at that point): `${element.text}`. " +
                "Reference only constructor parameters, companion/top-level values, or move the logic " +
                "into an init block.",
        )
    }

    /**
     * Qualifies a bare reference to a member property INHERITED from a compiled supertype with the implicit
     * `self` receiver — e.g. a class transpiled onto an engine base calling an inherited accessor (a
     * `@get:NativeName("GetCaster")` getter) → `self:GetCaster()`, or a plain inherited field → `self.field`.
     * Without this the reference lowers to an undefined free name/call.
     */
    override fun transpileImplicitReceiverMemberProperty(
        nativeName: String,
        context: TranspilerContext,
    ): String =
        if (nativeName.endsWith("()")) luaMethodCall("self", nativeName.removeSuffix("()"), "") else luaDot("self", nativeName)

    /**
     * Emits a Lua setter call for a bare property assignment with `@set:NativeName`.
     * Example: `acceptsfocus = true` (in class body)  →  `self:SetAcceptsFocus(true)`
     * For compound assignments the [rhsStr] is the pre-computed new-value expression.
     */
    override fun transpileBareMemberPropertyFunctionAssignment(
        leftExpr: KtNameReferenceExpression,
        setter: PropertyAccessInfo,
        rhsStr: String,
        context: TranspilerContext,
    ): String = "${bareAccessorReceiver()}${setter.name}($rhsStr)"

    /**
     * Transpiles a `null` literal.
     * Example: `null` -> `nil`
     */
    override fun transpileNull(): String = "nil"

    /**
     * Intercepts null-safe expressions used as statements to emit `ktox_safe_call(receiver, fn)`
     * instead of the double-evaluation `X ~= nil and f(X) or nil` pattern.
     *
     * The double-evaluation is only safe when `X` is a simple variable, but is dangerously
     * wrong when `X` is a complex expression (e.g. a function call), since it invokes the
     * function twice.  `ktox_safe_call` passes `X` once as a Lua argument and the Lua VM
     * evaluates it exactly once.
     *
     * Only triggers when the expression is a statement of the body holding it (see [isStatementOfItsBody]), so
     * expression-context uses such as `val result = x?.let { ... }` are unaffected.
     */
    override fun transpile(
        element: KtExpression,
        context: TranspilerContext,
    ) {
        // Kotlin's explicit no-op (`null -> Unit`, a body ending in `Unit`): there is nothing to
        // emit, and a bare name is not a lua STATEMENT — it emitted as one and the module failed
        // to load with a bare "syntax error" (pocket2 KTOX-ISSUES #261).
        if ((element as? KtNameReferenceExpression)?.getReferencedName() == "Unit") return
        // A `++`/`--` standing as a statement is the assignment, whatever core says of its value (the tail of a
        // `run { … }` written as `do … end` is one whose value nothing here reads): its in-place closure would start
        // the line with `(`, which lua 5.1 reads as a call continuing the previous statement.
        if (element is KtUnaryExpression &&
            (element.operationToken == KtTokens.PLUSPLUS || element.operationToken == KtTokens.MINUSMINUS)
        ) {
            getTranspilerWriter().sourceLineHint = element.kotlinLine()
            writer.line(stepStatement(element, context).second)
            return
        }
        if (element is KtSafeQualifiedExpression && element.isStatementOfItsBody()) {
            getTranspilerWriter().sourceLineHint = element.kotlinLine()
            if (transpileSafeDotAsStatement(element, context)) return
        }
        // A bare `run { … }` STATEMENT is just a scoped block — emit `do … end`, not an IIFE:
        // two ADJACENT IIFE statements are Lua 5.1's "ambiguous syntax (function call x new
        // statement)" load error (KTOX-ISSUES #33). Not when a `return@run` leaves the block: written
        // in place it returned from the enclosing function, so that block keeps its function.
        if (element is KtCallExpression && element.isScopeFunctionCall("run") &&
            element.valueArguments.size == element.lambdaArguments.size
        ) {
            val lambda = element.lambdaArguments.firstOrNull()?.getLambdaExpression()
            if (lambda != null && !lambda.isReturnTarget()) {
                getTranspilerWriter().sourceLineHint = element.kotlinLine()
                writer.beginBlock("do")
                lambda.bodyExpression?.let { transpile(it, context) }
                writer.endBlock()
                return
            }
        }
        // kotlin.contracts.contract { … } is a COMPILE-TIME declaration — the old emission
        // called a nil `contract` global at runtime (KTOX-ISSUES #39). Emit nothing.
        if (element is KtCallExpression &&
            (element.calleeExpression as? KtNameReferenceExpression)?.getReferencedName() == "contract" &&
            element.lambdaArguments.isNotEmpty() &&
            element.containingKtFile.writtenImportDirectives().any {
                it.importedFqName?.asString() == "kotlin.contracts.contract"
            }
        ) {
            return
        }
        super<KtExpressionTranspiler>.transpile(element, context)
    }

    /**
     * Whether this expression stands as a statement of the body holding it: a block's, a braceless `if`, `else` or
     * loop body's, or a `when` branch's. Only a block's used to count, so `if (sig != "") raiseSignal?.invoke(sig)`
     * wrote the value form `x ~= nil and x(sig) or nil` where Lua needs a statement: a syntax error that kept the whole
     * file from loading (roshandatingsim's DialogEngine).
     */
    private fun KtExpression.isStatementOfItsBody(): Boolean =
        when (parent) {
            is KtBlockExpression,
            is org.jetbrains.kotlin.psi.KtContainerNodeForControlStructureBody,
            is org.jetbrains.kotlin.psi.KtWhenEntry,
            -> true
            else -> false
        }

    /**
     * Emits a statement-level null-safe call using `ktox_safe_call`.
     * Returns `true` when the expression was handled and written to the writer,
     * or `false` when the caller should fall back to the expression-level path.
     */
    private fun transpileSafeDotAsStatement(
        e: KtSafeQualifiedExpression,
        context: TranspilerContext,
    ): Boolean {
        val selectorCall = e.selectorExpression as? KtCallExpression ?: return false
        val funcName =
            (selectorCall.calleeExpression as? KtNameReferenceExpression)
                ?.getReferencedName() ?: return false

        val rawReceiver = (e.receiverExpression as? KtNameReferenceExpression)?.getReferencedName()
        val receiver =
            if (rawReceiver != null) {
                stdlibReceiverMappings[rawReceiver]
                    ?: transpileExpression(e.receiverExpression, context)
            } else {
                transpileExpression(e.receiverExpression, context)
            }

        // apply/run: lambda body uses `self` as the implicit receiver, so transpile with
        // transpileBody (matching the expression-level handling in transpileSafeDot).
        if (selectorCall.isScopeFunctionCall("apply") || selectorCall.isScopeFunctionCall("run")) {
            val lambda =
                selectorCall.lambdaArguments.firstOrNull()?.getLambdaExpression()
                    ?: selectorCall.valueArguments
                        .firstOrNull()
                        ?.getArgumentExpression() as? KtLambdaExpression
            if (lambda != null) {
                val outerIndent = writer.indentOf(writer.currentIndent)
                writer.indent()
                val body = transpileBody(lambda.bodyExpression, context)
                writer.dedent()
                writer.line("ktox_safe_call($receiver, function(${rebindingAliasInside(lambda)})\n$body\n${outerIndent}end)")
                return true
            }
        }

        // let/also/takeIf (SCOPE_FUNCTIONS): the lambda is a regular argument — transpileArgs
        // handles the function(it)/function(param) wrapping.
        if (funcName in KotlinMetadata.SCOPE_FUNCTIONS && selectorCall.isStdlibEligibleCall()) {
            val args = transpileArgs(selectorCall, context)
            writer.line(
                if (args.isEmpty()) "ktox_safe_call($receiver)" else "ktox_safe_call($receiver, $args)",
            )
            return true
        }

        // Other isKtoxLibFunction calls (iterable, map, string functions): desugar via
        // emitNullSafeBlock so call semantics are preserved while avoiding double evaluation.
        // The empty callback is intentional: as a statement the final temp variable's value
        // is discarded, so there is nothing to assign or return.
        if (isKtoxLibFunction(funcName) &&
            selectorCall.isStdlibEligibleCall() &&
            routesToCollectionHelper(e.receiverExpression, funcName, selectorCall)
        ) {
            val chain = e.extractNullSafeChain()
            if (chain != null) {
                emitNullSafeBlock(chain, context) { /* result discarded — statement use */ }
                return true
            }
        }

        // Plain method call as a STATEMENT (`h?.Reset()`, incl. lowered safe setter writes
        // `h?.SetHp(5)`): the expression form `h and h:Reset()` is NOT a valid Lua statement, so emit
        // an `if` guard. Restricted to a simple-name/this receiver (interpolating anything else would
        // re-evaluate it) and to callees no lua-specific map claims (stdlib ops and primitive
        // extensions keep their routing above / in the expression path).
        if ((e.receiverExpression is KtNameReferenceExpression || e.receiverExpression is KtThisExpression) &&
            !selectorCall.isStdlibEligibleCall() &&
            primitiveExtensionFunctions[selectorCall.sourceCalleeName() ?: funcName] == null
        ) {
            val args = transpileArgs(selectorCall, context)
            val call =
                if (funcName in fileTranspiler?.extensionFreeFaceNames.orEmpty()) {
                    // A free face is not on the receiver's table — see the guard on the plain-call
                    // colon branch. The safe form keeps the nil check the statement already wraps.
                    freeExtensionCall(funcName, receiver, args)
                } else if (selectorCall.getUserData(KtoxLoweringPass.FUNCTION_VALUE_INVOKE) == true) {
                    // Explicit `?.invoke()` on a FUNCTION VALUE (#153/#158): the receiver IS the
                    // function — the colon form indexes the function value at runtime.
                    "$receiver($args)"
                } else if (selectorCall.getUserData(KtoxLoweringPass.RECEIVER_FUNCTION_VALUE_CALL) == true) {
                    // `value?.fn()` on a function VALUE with a receiver: the receiver is its argument.
                    freeExtensionCall(funcName, receiver, args)
                } else if (selectorCall.getUserData(KtoxLoweringPass.FUNCTION_PROPERTY_CALL) == true) {
                    // A function-typed PROPERTY invocation: the colon form would inject the
                    // receiver as the stored lambda's first argument (KTOX-ISSUES #11).
                    "${luaDot(receiver, funcName)}($args)"
                } else if (selectorCall.getUserData(KtoxLoweringPass.OPERATOR_INVOKE_CALL) == true) {
                    operatorInvokeOn(luaDot(receiver, funcName), selectorCall, args)
                } else if (selectorCall.getUserData(KtoxLoweringPass.RUNTIME_CLASS_STATIC) != null) {
                    // A runtime class's companion static (`Result.success(x)`): the runtime table's own function.
                    "ktox_${selectorCall.getUserData(KtoxLoweringPass.RUNTIME_CLASS_STATIC)}.$funcName($args)"
                } else {
                    rejectUnloweredStandardLibraryCall(selectorCall, funcName)
                    luaMethodCall(receiver, funcName, args)
                }
            writer.line("if $receiver ~= nil then $call end")
            return true
        }

        // COMPLEX receivers (`find(x)?.SetLevel(1)`): desugar through the null-safe block - temps
        // keep the receiver single-evaluation, and the expression and-form is NOT a valid statement.
        run {
            val chain = e.extractNullSafeChain()
            if (chain != null) {
                emitNullSafeBlock(chain, context) { /* result discarded - statement use */ }
                return true
            }
        }

        return false
    }

    override fun transpileOther(
        e: KtExpression?,
        context: TranspilerContext,
    ): String {
        if (e == null) return "nil"
        // fileTranspiler is nullable by design — it can be absent when the expression
        // transpiler is created outside the normal file-transpilation pipeline (e.g.
        // in tests that instantiate LuaExpressionTranspiler directly).  When absent,
        // fall back to the legacy runtime-error behaviour to avoid false positives.
        if (fileTranspiler?.failOnUnsupported == true) {
            throw KtoxUnsupportedException.forElement(e)
        }
        val snippet =
            e.text
                .take(80)
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
        return "error(\"ktox: unsupported expression (${e::class.simpleName}): $snippet\")"
    }

    // A class is a TABLE and a method is a field on it, so reaching the base implementation is a call
    // on the base table with an explicit self — the `:` sugar would dispatch through __index and find
    // the override again, which is an infinite recursion.
    override fun transpileSuperCall(
        superClass: String,
        member: String,
        args: String,
        context: TranspilerContext,
    ): String = "${luaDot(superClass, member)}(self${if (args.isEmpty()) "" else ", $args"})"

    override fun transpileBoundCallableReference(
        e: KtCallableReferenceExpression,
        name: String,
        context: TranspilerContext,
    ): String = "function(...) return self:$name(...) end"

    /**
     * An INSTANCE-LIKE object defines its members colon (#152), so a detached `Owner.name` hands
     * the first argument to `self` and shifts the rest; the forwarder dispatches on the object.
     */
    override fun transpileObjectMemberCallableReference(
        e: KtCallableReferenceExpression,
        ownerName: String,
        name: String,
        instanceLike: Boolean,
        context: TranspilerContext,
    ): String = if (instanceLike) "function(...) return ${luaMethodCall(ownerName, name, "...")} end" else luaDot(ownerName, name)

    override fun transpileExplicitReceiverCallableReference(
        e: KtCallableReferenceExpression,
        receiver: String,
        name: String,
        context: TranspilerContext,
    ): String =
        extensionPropertyReferenceGetter(e)
            ?.let { "function(...) return $it($receiver) end" }
            ?: extensionReferenceFreeName(e, name)
                ?.let { "function(...) return ${freeExtensionCall(it, receiver, "...")} end" }
            ?: "function(...) return $receiver:$name(...) end"

    /**
     * The free GETTER a bound reference to an EXTENSION PROPERTY reads through — the name core
     * composed for a class receiver, else this emitter's own for a builtin receiver (the
     * `string_shout` face every read of the property already routes to) — or null when the
     * reference names no extension property. A property reference is a read of the getter, and a
     * colon expansion of it (`self:p(...)`) is a nil method.
     */
    private fun extensionPropertyReferenceGetter(e: KtCallableReferenceExpression): String? {
        val property = e.getUserData(KtoxLoweringPass.REFERENCE_EXTENSION_PROPERTY) ?: return null
        return property.freeName ?: extensionProperties[property.name]
    }

    /**
     * A Kotlin collection member that CORE classified as the stdlib's, but which no `ktox_` helper
     * implements, is about to be emitted as `receiver:name(args)` — a colon call on a plain lua
     * table, which is a nil method the first time it runs.
     *
     * That is the lua face of the JS defect in #220/#221: `list.removeAll { … }` and
     * `list.sortBy { … }` have no lowering in either target, and emitting them verbatim produces
     * output that loads clean and dies in a code path a type-checker already blessed. A member that
     * reaches runtime undefined is the worst outcome available, so it fails the BUILD instead.
     */
    private fun rejectUnloweredCollectionMember(
        call: KtCallExpression,
        name: String,
    ) {
        if (!call.isStdlibEligibleCall()) return
        // The view-mutation rejection carries the ACTIONABLE reason ("mutate the map directly"), so it
        // wins over the generic no-lowering message for a name that happens to have neither.
        rejectMapViewMutation(call, name, (call.parent as? KtQualifiedExpression)?.receiverExpression)
        // Core resolved the OVERLOAD and found no rendering for it — a Regex argument, an IntRange, a
        // Java format spec. The message it built names the parameter and says why, which a name-keyed
        // guard here could not: the name is fine, the spelling is not (#235).
        call.stringSurfaceRejection()?.let { throw KtoxUnsupportedException(it) }
        if (isKtoxLibFunction(name)) return
        // MAP_MEMBERS is the read-only twin of MUTABLE_COLLECTION_MEMBERS and belongs in the SAME
        // condition: without it there was no reject-set for the Map surface at all, so
        // `m.withDefault { … }`, `e.setValue(9)` and `m.iterator()` each landed as a colon call on a
        // plain table — loads clean, nil method the first time it runs (#234, one type over).
        // [KotlinMetadata.TUPLE_COMPONENT_FUNCTIONS] joins them for ARITY consistency. MAP_MEMBERS
        // registers `component1`/`component2` (Map.Entry has exactly two) and nothing registers
        // `component3`, so a componentN call core left stdlib-eligible — an unresolvable receiver —
        // failed the build at arities 1 and 2 and emitted `recv:component3()` at 3: a nil method the
        // first time it runs, the very outcome this guard exists to prevent. A componentN on a class
        // the PROGRAM declares no longer reaches here at all; core stamps it a member call.
        // STRING_FUNCTIONS and the Char registries belong in the SAME condition. Without them the
        // whole String surface had no reject-set at all: a name core CLAIMED and this emitter never
        // implemented (`replaceFirstChar`, `subSequence`, `ifBlank`, `toBooleanStrict`, the entire
        // Char family) went out as a colon call on a lua string — loads clean, nil method the first
        // time it runs, and on a string LITERAL receiver it does not even load (#235).
        // The String and Char registries only count for a receiver CORE TYPED as a string: `hashCode`
        // is in STRING_FUNCTIONS and is also a perfectly ordinary method on a program class, and the
        // reject-set must not swallow that. A receiver core could not type keeps the old behaviour.
        val stringSurface =
            call.hasCharSequenceReceiver() &&
                (name in KotlinMetadata.STRING_FUNCTIONS || name in KotlinMetadata.CHAR_FUNCTIONS)
        if (!stringSurface &&
            name !in KotlinMetadata.ITERABLE_FUNCTIONS &&
            name !in KotlinMetadata.MUTABLE_COLLECTION_MEMBERS &&
            name !in KotlinMetadata.MAP_MEMBERS &&
            name !in KotlinMetadata.TUPLE_COMPONENT_FUNCTIONS
        ) {
            return
        }
        throw KtoxUnsupportedException(
            "ktox: '$name' has no lua lowering and a lua string/table has no such method — " +
                "`${call.text.take(120)}` at ${call.containingKtFile.name} line ${call.kotlinLine()}. " +
                "Emitting it would load fine and be a nil method the first time it runs. Add a " +
                "ktox_$name helper, or rewrite the call (build a NEW list rather than mutating in place).",
        )
    }

    /**
     * Refuses a call the frontend bound to a Kotlin standard library function that core classified for no lowering
     * ([isUnloweredStandardLibraryCall]), at the point it would be written out verbatim: a colon call or a global no lua
     * runtime defines, which loads fine and is a nil call the first time it runs (#234).
     */
    private fun rejectUnloweredStandardLibraryCall(
        call: KtCallExpression,
        name: String,
    ) {
        if (!call.isUnloweredStandardLibraryCall()) return
        throw KtoxUnsupportedException(
            "ktox: '$name' is a Kotlin standard library function with no lua lowering — `${call.text.take(120)}` at " +
                "${call.containingKtFile.name} line ${call.kotlinLine()}. Emitting it would load fine and be a nil call " +
                "the first time it runs. Add a lowering for it, or write the call another way.",
        )
    }

    /**
     * A Grouping operation core classified ([com.isycat.ktox.core.KtoxGrouping]): its runtime helper, handed the grouping,
     * the call's arguments and, for a key that compares structurally, the key comparer. A To form's result is its
     * destination, whose key type names the comparer. [args] are the call's arguments, already rendered: a caller that
     * rendered them once must not render them again, or whatever they hoist is emitted twice.
     */
    internal fun groupingCall(
        op: com.isycat.ktox.core.KtoxGrouping.Op,
        receiver: String,
        call: KtCallExpression,
        args: String,
    ): String {
        val keyed = if (op.hasDestination) call.valueArguments.firstOrNull()?.getArgumentExpression() else callResultNode(call)
        val eq = keyComparerExpression(keyed, fileTranspiler?.resolution)
        return "ktox_grouping_${op.helper}(" + listOfNotNull(receiver, args.ifEmpty { null }, eq).joinToString(", ") + ")"
    }

    /** A `ktox_` helper call's chosen helper NAME and the receiver expression it is handed. */
    private data class HelperRoute(
        val name: String,
        val receiver: String,
    )

    /**
     * `associateBy(key, value)` with a VALUE transform is its own helper (ktox_associateByValue): the plain helper's
     * third slot is the key comparer, which the transform landed in - every value was the element itself.
     */
    private fun valueTransformAware(
        funcName: String,
        selector: KtCallExpression,
    ): String =
        when {
            funcName == "associateBy" && selector.valueArguments.size == 2 -> "associateByValue"
            // A sorted set or map made WITH a comparer is a helper of its own: the natural-order one takes only the
            // trailing structural comparer, and a comparer in that slot would be read as one.
            (funcName == "toSortedSet" || funcName == "toSortedMap") && selector.valueArguments.isNotEmpty() ->
                funcName + "With"
            else -> funcName
        }

    /**
     * Chooses the `ktox_` helper and the receiver shape for a collection/map op — the one place the
     * map-vs-list decision is made, so the plain-dot and safe-call paths cannot diverge.
     *
     * Three routes, in order:
     *  1. a DESTRUCTURED lambda over a map-shaped receiver → the `(k, v)` [MAP_ENTRY_ROUTING] helper,
     *     with a trailing `.entries` stripped (those helpers take the map itself).
     *  2. `filter`/`filterNot` with an ENTRY lambda over a map → the map→map entry-callback helper.
     *     Kotlin's `Map.filter` answers a MAP, so this cannot use the entry-array route below.
     *  3. anything else over a MAP receiver → the list helper over `ktox_entries(recv)`. This is the
     *     branch that was missing for a DIRECT map receiver: `m.forEach { … }`, `m.map { … }`,
     *     `m.toList()`, `m.maxByOrNull { … }` all handed the map to a helper walking `for i = 1, #t`,
     *     which is zero iterations on a string-keyed table. No error — just empty answers.
     *
     * `ktox_entries($receiver)` names the receiver ONCE, so a call-valued receiver is evaluated once.
     */
    private fun helperRouteFor(
        e: KtQualifiedExpression,
        selector: KtCallExpression,
        funcName: String,
        receiver: String,
        context: TranspilerContext,
    ): HelperRoute {
        val receiverExpr = e.receiverExpression
        // Kotlin's keys/values/entries are WRITE-THROUGH views; ktox_keys/values/entries materialize
        // a snapshot, so `m.keys.remove(k)` mutated the copy and the write vanished with no error.
        // This has to sit HERE rather than in rejectUnloweredCollectionMember, because the mutators
        // do have helpers and so never reach that guard.
        rejectMapViewMutation(selector, funcName, receiverExpr)
        val entryRouted =
            MAP_ENTRY_ROUTING[funcName]?.takeIf {
                selector.hasDestructuringLambdaArg && destructuredLambdaRoutesToMap(receiverExpr)
            }
        val mapFilterRouted =
            MAP_FILTER_ENTRY_ROUTING[funcName]?.takeIf {
                entryRouted == null &&
                    !selector.hasDestructuringLambdaArg &&
                    receiverExpr.resolvesToMapType()
            }
        val name =
            entryRouted ?: mapFilterRouted
                ?: comparerAwareHelperName(
                    setAwareHelperName(valueTransformAware(funcName, selector), receiverExpr),
                    receiverExpr,
                    fileTranspiler?.resolution,
                )
        // EVERY helper that is not one of the map (k, v) forms hands its lambda ONE element, so a
        // destructured parameter must unpack that element — not become two positional parameters.
        // Gating this on MAP_ENTRY_ROUTING meant only the eight names with a map variant were
        // stamped, and `entries.find { (_, v) -> … }` emitted `function(_, v)` against a
        // one-argument `ktox_find` callback: `v` was always nil (KTOX-ISSUES #219).
        if (name !in TWO_ARG_CALLBACK_HELPERS) {
            val stamp =
                if (yieldsEntryRecords(receiverExpr) || receiverExpr.resolvesToMapType()) {
                    ENTRY_RECORD_DESTRUCTURED_LAMBDA
                } else {
                    LIST_DESTRUCTURED_LAMBDA
                }
            selector.destructuringLambdaArg?.putUserData(stamp, true)
        }
        val hasCallback = selector.lambdaArguments.isNotEmpty() || selector.valueArguments.isNotEmpty()
        val effectiveReceiver =
            when {
                entryRouted != null || mapFilterRouted != null ->
                    entriesReceiverBase(receiverExpr)?.let { transpileExpression(it, context) } ?: receiver
                emitsMapShapedIntermediate(receiverExpr) -> "ktox_entries($receiver)"
                mapReceiverIteratesEntries(receiverExpr, name, hasCallback) -> "ktox_entries($receiver)"
                else -> receiver
            }
        // `m.iterator()` (core's MAP_TYPED_VALUE on the receiver): the map's own iterator, whose `remove` reaches the
        // map - over an entry snapshot it would remove from the snapshot.
        if (name == "iterator" && receiverExpr.getUserData(KtoxLoweringPass.MAP_TYPED_VALUE) == true) return HelperRoute("mapIterator", receiver)
        // A map's toList: its entries as Pairs, which print `(k, v)` - entry records printed `[k, v]`.
        if (name == "toList" && receiverExpr.getUserData(KtoxLoweringPass.MAP_TYPED_VALUE) == true) return HelperRoute("mapToPairs", receiver)
        return HelperRoute(name, effectiveReceiver)
    }

    /**
     * The emitted FREE-function name a bound `recv::member` reference routes to, or null when the
     * plain colon expansion is right — the reference names a MEMBER, or a SOURCE-class-receiver
     * extension, which dispatches as a colon method by its own name.
     *
     * The call-site twin of [extensionSelectorName], with one difference that is the whole of #213:
     * a reference has no arguments, so neither the `::class` gate nor a member shadow check can run.
     * CORE stamps which callable the frontend actually bound, which answers both outright.
     */
    private fun extensionReferenceFreeName(
        e: KtCallableReferenceExpression,
        name: String,
    ): String? {
        val receiverFqn = e.referenceExtensionReceiverFqn() ?: return null
        // The one the frontend bound, a source's or a library's, with the suffix of the overload it chose.
        boundExtensionFreeFace(e)?.let { return it }
        primitiveExtensionFunctions[name]?.let { return it }
        val candidates = fileTranspiler?.ambiguousExtensionFunctions?.get(name) ?: return null
        val receiverSimple = receiverFqn.substringAfterLast('.')
        return candidates
            .filter { it.receiverBaseType == receiverSimple }
            .distinct()
            .singleOrNull()
            ?.emittedName
    }

    /**
     * Transpiles a local property declaration statement.
     * Example: `val x = 1` -> `local x = 1`
     */
    override fun transpileLocalProperty(
        property: KtProperty,
        context: TranspilerContext,
    ) {
        // Lua-specific implementation already exists, but now we're overriding the core method
        doTranspileLocalProperty(property, context)
    }

    /**
     * Lowers `lhs ?: <jump>` (elvis with a return/throw/break/continue RHS) in statement position to
     * a Lua null-guard, since the jump is a statement and cannot be an argument to `ktox_elvis`.
     * Example: `foo() ?: return` -> `if (foo()) == nil then return end`.
     *
     * The LHS MUST be parenthesized: safe-call chains render as `guard and value or nil`
     * forms, and Lua's `==` binds TIGHTER than `and`/`or` — the unparenthesized
     * `... or nil == nil` parses as `... or (nil == nil)`, an always-true condition that
     * made every such guard jump unconditionally (pocket2: evolution never fired).
     */
    override fun tryTranspileJumpElvisStatement(
        element: KtExpression,
        context: TranspilerContext,
    ): Boolean {
        val parts = element.asElvisWithJump() ?: return false
        val (lhs, jump) = parts
        writer.beginBlock("if (${transpileExpression(lhs, context)}) == nil then")
        transpile(jump, context)
        writer.endBlock()
        return true
    }

    /**
     * Transpiles an `if` expression.
     * Example: `if (a) b else c` -> `a and b or c` (as expression) or `if a then b else c end` (as statement)
     */
    override fun transpileIf(
        e: KtIfExpression,
        context: TranspilerContext,
        inline: Inline,
    ): String {
        if (!inline.value) return transpileIfExpression(e, context)

        val cond = transpileExpression(e.condition, context)
        writer.beginBlock("if $cond then")
        e.then?.let { transpile(it, context) }
        val els = e.`else`
        if (els != null) {
            writer.dedent()
            if (els is KtIfExpression) {
                writer.line("elseif ${transpileExpression(els.condition, context)} then")
                writer.indent()
                els.then?.let { transpile(it, context) }
                val nested = els.`else`
                if (nested != null) {
                    writer.dedent()
                    writer.line("else")
                    writer.indent()
                    transpile(nested, context)
                }
            } else {
                writer.line("else")
                writer.indent()
                transpile(els, context)
            }
        }
        writer.endBlock()
        return ""
    }

    /**
     * Transpiles a `while` loop statement.
     * Example: `while (x > 0) { ... }` -> `while x > 0 do ... end`
     */
    override fun transpileWhile(
        expression: KtWhileExpression,
        context: TranspilerContext,
    ) {
        val cond = transpileExpression(expression.condition, context)
        writer.beginBlock("while $cond do")
        expression.body?.let { transpile(it, context) }
        writeLoopBodyLabels(expression)
        writer.endBlock()
        writeLabelAfterLoop(expression)
    }

    /**
     * Transpiles a `do-while` loop statement.
     * Example: `do { ... } while (x > 0)` -> `repeat ... until not (x > 0)`
     */
    override fun transpileDoWhile(
        expression: KtDoWhileExpression,
        context: TranspilerContext,
    ) {
        writer.beginBlock("repeat")
        expression.body?.let { transpile(it, context) }
        writeLoopBodyLabels(expression)
        writer.endBlock("until not (${transpileExpression(expression.condition, context)})")
        writeLabelAfterLoop(expression)
    }

    /**
     * Transpiles a `for` loop statement.
     * Example: `for (i in 1..10) { ... }` -> `for i = 1, 10 do ... end`
     */
    override fun transpileFor(
        expression: KtForExpression,
        context: TranspilerContext,
    ) {
        val loopParam = expression.loopParameter
        val destr = loopParam?.destructuringDeclaration

        // Destructuring loop. Two distinct element shapes:
        //  - a MAP range yields (k, v) directly: for k, v in pairs(map) do
        //  - anything else is a LIST of records ({index, value} from withIndex(),
        //    {first, second} Pairs, componentN data classes) — pairs() over it would
        //    bind k to ARRAY INDICES and v to the record itself, so the record must be
        //    destructured per element (1-based, same convention as `val (a, b) = expr`).
        if (destr != null) {
            val entriesBase = entriesReceiverBase(expression.loopRange)
            val range = entriesBase ?: expression.loopRange
            val isMapIteration = entriesBase != null || range?.resolvesToMapType() == true
            if (isMapIteration) {
                // ktox_mpairs, not pairs(): Kotlin map iteration is INSERTION-ordered
                // (LinkedHashMap), and pairs() is hash order. The helper walks the ordered
                // map's metatable key list and degrades to pairs() for a metatable-less map
                // (one that round-tripped the wire).
                val params = destr.entries.joinToString(", ") { it.name ?: "_" }
                writer.beginBlock(
                    "for $params in ktox_mpairs(${transpileExpression(range, context)}) do",
                )
                openNullSlots(destr.entries)
            } else {
                writer.beginBlock(
                    "for _, __ktox_e in ipairs(${transpileExpression(range, context)}) do",
                )
                for ((index, entry) in destr.entries.withIndex()) {
                    writer.line("local ${entry.name ?: "_"} = __ktox_e[${index + 1}]")
                }
            }
            expression.body?.let { transpile(it, context) }
            writeLoopBodyLabels(expression)
            writer.endBlock()
            writeLabelAfterLoop(expression)
            return
        }

        val param = loopParam?.name ?: "_"
        val range = expression.loopRange
        // The variable walks the SLOTS, and a slot holding a null holds the sentinel. Opening it once at the top of
        // the body is the whole body's read: a loop variable is an ordinary local and nothing else writes it.
        val opensItsElement = loopParam?.getUserData(KtoxLoweringPass.NULL_SLOT_READ) == true

        // The COUNTED loop, from core's one decomposition of the range (#238): which bound is
        // exclusive, which way it counts and what the stride is. Each backend used to decide that for
        // itself, which is exactly how ktox-js came to have no `step` at all.
        val counted = expression.getUserData(KtoxLoweringPass.NUMERIC_RANGE_LOOP)
        if (counted != null) {
            val start = transpileExpression(counted.start, context)
            val rendered = transpileExpression(counted.end, context)
            val end = if (counted.endExclusive) "$rendered - 1" else rendered
            val stride = counted.step?.let { transpileExpression(it, context) }
            val stepPart =
                when {
                    counted.descending -> ", -${stride ?: "1"}"
                    stride != null -> ", $stride"
                    else -> ""
                }
            writer.beginBlock("for $param = $start, $end$stepPart do")
        } else if (range is KtBinaryExpression) {
            // A BINARY that is not a numeric range (`for (x in a + b)`) — the value it evaluates to
            // is the sequence, so it iterates like any other.
            writer.beginBlock("for _, $param in ipairs(${transpileExpression(range, context)}) do")
        } else {
            // Kotlin `for (i in xs.indices)` — `.indices` is a stdlib List/Array property with
            // no lua counterpart (the raw read is nil and ipairs(nil) crashes). Lower to the
            // numeric 0-based loop over the table length (pocket2 KTOX-ISSUES #72).
            val indicesReceiver =
                (range as? KtDotQualifiedExpression)
                    ?.takeIf {
                        (it.selectorExpression as? KtNameReferenceExpression)
                            ?.getReferencedName() == "indices"
                    }?.receiverExpression
            if (indicesReceiver != null) {
                writer.beginBlock("for $param = 0, #${transpileExpression(indicesReceiver, context)} - 1 do")
            } else {
                val receiver = transpileExpression(range, context)
                val varType =
                    (range as? KtNameReferenceExpression)?.let { ref ->
                        ref.resolveLocalVariableType(ref.getReferencedName())
                    } ?: (range as? KtThisExpression)?.let { "this" }

                if (varType != null && KotlinInfix.ITERATOR in (operatorOverloadClasses[varType] ?: emptySet())) {
                    writer.beginBlock("for $param in $receiver:iterator() do")
                } else if (range?.resolvesToMapType() == true) {
                    // `for (e in map)` iterates `Map.Entry` in Kotlin. A lua map lives in a table's
                    // HASH part, so `ipairs(m)` ran ZERO times for a string-keyed map — the loop body
                    // never executed and no error was raised. The DESTRUCTURED form
                    // (`for ((k, v) in map)`) was already correct, which is what hid this.
                    writer.beginBlock("for _, $param in ipairs(ktox_entries($receiver)) do")
                } else if (
                    expression.getUserData(KtoxLoweringPass.ITERATION_DISPATCH) == true ||
                    (range != null && range.resolvesToSequenceType())
                ) {
                    // Or a range typed as Kotlin's Iterable or Collection (core's ITERATION_DISPATCH), which may be a
                    // program's own class: ktox_iter walks it through its iterator, and a list by its array.
                    // A sequence is an object whose ARRAY part is EMPTY, so `ipairs(seq)` yielded nothing and the loop
                    // body never ran. No error, no output: `for (x in xs.asSequence()) n += x` answered 0 where Kotlin
                    // answers 6.
                    // ktox_iter dispatches on the metatable, so it also covers a receiver the type
                    // oracle cannot classify, and the range is rendered ONCE.
                    writer.beginBlock("for _, $param in ktox_iter($receiver) do")
                } else if (range != null && producesString(range, nonNullOnly = true)) {
                    // `for (ch in "abc")` iterates CHARACTERS. A lua string is not a table, so
                    // ipairs over it raised "table expected" — the one shape in this ladder that
                    // announced itself rather than looping zero times.
                    writer.beginBlock("for _, $param in ipairs(ktox_toCharArray($receiver)) do")
                } else {
                    writer.beginBlock("for _, $param in ipairs($receiver) do")
                }
            }
        }
        if (opensItsElement) writer.line("$param = ktox_unbox($param)")
        expression.body?.let { transpile(it, context) }
        writeLoopBodyLabels(expression)
        writer.endBlock()
        writeLabelAfterLoop(expression)
    }

    /** Opens every destructured name core marked as reading a slot that can hold a null. */
    private fun openNullSlots(entries: List<org.jetbrains.kotlin.psi.KtDestructuringDeclarationEntry>) {
        for (entry in entries) {
            val name = entry.name ?: continue
            if (entry.getUserData(KtoxLoweringPass.NULL_SLOT_READ) == true) writer.line("$name = ktox_unbox($name)")
        }
    }

    /**
     * The labels a loop body ends with: `::continue::` for its own `continue`s, and one of its own for
     * a `continue@label` from a loop nested inside it.
     */
    private fun writeLoopBodyLabels(loop: org.jetbrains.kotlin.psi.KtLoopExpression) {
        if (loop.bodyContinuesThisLoop()) writer.line("::continue::")
        loop.getUserData(KtoxLoweringPass.LOOP_JUMP_TARGET)?.takeIf { it.continues }?.let {
            writer.line("::__ktox_continue${it.id}::")
        }
    }

    /** The label a `break@label` from a loop nested inside [loop] jumps to. */
    private fun writeLabelAfterLoop(loop: org.jetbrains.kotlin.psi.KtLoopExpression) {
        loop.getUserData(KtoxLoweringPass.LOOP_JUMP_TARGET)?.takeIf { it.breaks }?.let {
            writer.line("::__ktox_break${it.id}::")
        }
    }

    /**
     * Transpiles a `break` statement.
     * Example: `break` -> `break`; `break@outer` from a nested loop -> `goto __ktox_break0`
     */
    override fun transpileBreak(
        expression: KtBreakExpression,
        context: TranspilerContext,
    ) {
        writer.line(loopJump(expression))
    }

    /**
     * Transpiles a `continue` statement.
     *
     * Lua 5.2+ supports `goto continue` paired with a `::continue::` label placed
     * at the end of the enclosing loop body. Every loop transpilation in this file
     * emits `::continue::` when the body contains a `continue` statement.
     *
     * Example: `continue` -> `goto continue`
     */
    override fun transpileContinue(
        expression: KtContinueExpression,
        context: TranspilerContext,
    ) {
        writer.line(loopJump(expression))
    }

    /**
     * A `break` / `continue` as lua writes it: out of the innermost loop, to an outer loop's label, or —
     * from inside a try body, whose pcall closure no jump can leave — as a marker that try performs.
     */
    private fun loopJump(jump: org.jetbrains.kotlin.psi.KtExpressionWithLabel): String {
        // Leaving an inlined lambda on its way (core's NON_LOCAL_EXIT): thrown to the loop's landing.
        jump.getUserData(KtoxLoweringPass.NON_LOCAL_EXIT)?.let { exit ->
            val kind = if (jump is KtBreakExpression) "break" else "continue"
            return "error({__ktox_exit = __ktox_exit${exit.targetId}, k = \"$kind\"}, 0)"
        }
        return if (jump.tryBlocksLeftForLoop().isNotEmpty()) {
            // `do … end`: a `return` has to end its block, and the jump may sit anywhere in one.
            "do return {__ktox_jump = \"${loopJumpMarker(jump)}\"} end"
        } else {
            loopJumpStatement(jump)
        }
    }

    /** The name of the marker a loop jump carries out of a try body. */
    private fun loopJumpMarker(jump: org.jetbrains.kotlin.psi.KtExpressionWithLabel): String =
        (if (jump is KtBreakExpression) "break" else "continue") +
            (jump.getUserData(KtoxLoweringPass.OUTER_LOOP_JUMP)?.toString() ?: "")

    /**
     * Whether Lua finds a statement after [jump] in its block, where a `return` or a `break` must END the block: a
     * later statement of the jump's own block, or the labels a loop that also continues writes after its body.
     */
    private fun isFollowedInItsBlock(jump: org.jetbrains.kotlin.psi.KtExpressionWithLabel): Boolean =
        jump.isDirectStatementOfContinuingLoop() ||
            (jump.parent as? KtBlockExpression)?.statements?.lastOrNull().let { it != null && it !== jump }

    /** The plain statement for a loop jump, where no closure stands between it and its loop. */
    private fun loopJumpStatement(jump: org.jetbrains.kotlin.psi.KtExpressionWithLabel): String {
        val outer = jump.getUserData(KtoxLoweringPass.OUTER_LOOP_JUMP)
        return if (jump is KtBreakExpression) {
            when {
                outer != null -> "goto __ktox_break$outer"
                // LuaJIT holds `break` to ending its block, as Lua 5.1 does; LuaJ, which the load check runs, does not.
                isFollowedInItsBlock(jump) -> "do break end"
                else -> "break"
            }
        } else {
            if (outer != null) "goto __ktox_continue$outer" else "goto continue"
        }
    }

    /**
     * Transpiles a `try` statement.
     *
     * The body runs inside a pcall CLOSURE; on success `__r` carries a marker table when a
     * DIRECT `return` fired inside the body (see [transpileReturn]) — the epilogue re-raises
     * it as a real return of the enclosing function (KTOX-ISSUES #17). Catch clauses
     * TYPE-MATCH the error via `ktox_exception_matches` — a specific-typed catch that does
     * not match re-raises after finally, and multiple clauses run FIRST-MATCH-ONLY
     * (KTOX-ISSUES #15).
     */
    override fun transpileTry(
        expression: KtTryExpression,
        context: TranspilerContext,
    ) = emitTry(expression, context, implicitReturn = false)

    /**
     * A try whose value the enclosing function returns: the body's last expression leaves the pcall as
     * the direct-return marker, and a catch's is held in `__v` until `finally` has run.
     */
    override fun transpileTryAsImplicitReturn(
        expression: KtTryExpression,
        context: TranspilerContext,
    ) = emitTry(expression, context, implicitReturn = true)

    private fun emitTry(
        expression: KtTryExpression,
        context: TranspilerContext,
        implicitReturn: Boolean,
    ) {
        val catches = expression.catchClauses
        val hasCatch = catches.isNotEmpty()
        val hasFinally = expression.finallyBlock != null
        // With a finally, the catch clauses run in a pcall closure of their own (emitCatchClosure): a value,
        // a return, a loop jump or an error leaving a catch comes back here, and finally runs first.
        val catchesInClosure = hasCatch && hasFinally
        val bodyValue = expression.tryBlock.statements.lastOrNull()?.takeIf { implicitReturn && it.isValueTail() }
        val propagatesReturn = expression.bodyPropagatesReturn() || bodyValue != null
        // A try nested inside ANOTHER try's body re-raises INTO that outer pcall closure —
        // the propagated return must stay wrapped for the outer epilogue.
        val selfInsideOuterTry = expression.nearestPcallTryBlock() != null
        // The lowering's wrap around a body that non-local exits leave (core's NON_LOCAL_EXIT_TARGET).
        val exitTarget = catches.singleOrNull()?.getUserData(KtoxLoweringPass.NON_LOCAL_EXIT_TARGET)

        if (implicitReturn && hasCatch && !catchesInClosure && exitTarget == null) writer.line("local __v")
        // A fresh token per run of the body: an exit carries its own run's, so a recursive call's exit
        // lands where it was thrown.
        if (exitTarget != null) writer.line("local __ktox_exit${exitTarget.id} = {}")
        writer.beginBlock("local __ok, __r = pcall(function()")
        val innerWriter = writer.createInnerWriter()
        val innerTranspiler = makeInner(innerWriter)
        // Context follows the body into the inner writer (#142: context-routed statements
        // like `when` would otherwise write to the OUTER writer, scrambling the pcall body).
        val innerContext = context.makeInner(innerWriter, innerTranspiler)
        if (bodyValue == null) {
            innerTranspiler.transpile(expression.tryBlock, innerContext)
        } else {
            expression.tryBlock.statements.dropLast(1).forEach { innerTranspiler.transpile(it, innerContext) }
            innerWriter.line("return {${innerTranspiler.asExpression(bodyValue, innerContext)}}")
        }
        writer.raw(innerWriter.toString())
        writer.endBlock("end)")

        if (exitTarget != null) {
            // The landing: an exit carrying this run's token performs its jump; anything else goes on.
            writer.beginBlock("if not __ok then")
            writer.beginBlock("if type(__r) == \"table\" and __r.__ktox_exit == __ktox_exit${exitTarget.id} then")
            val kinds = exitTarget.kinds
            when {
                JumpKind.RETURN in kinds -> writer.line("return __r.v")
                JumpKind.BREAK in kinds && JumpKind.CONTINUE in kinds -> {
                    writer.line("if __r.k == \"break\" then break end")
                    writer.line("goto continue")
                }
                JumpKind.BREAK in kinds -> writer.line("break")
                else -> writer.line("goto continue")
            }
            writer.endBlock()
            writer.line("error(__r, 0)")
            writer.endBlock()
            emitMarkerEpilogue("__ok", "__r", listOf(expression.tryBlock), propagatesReturn, selfInsideOuterTry)
            return
        }

        // A try a non-local exit can pass through takes no catch-all shortcut: every clause matches
        // explicitly, and ktox_exception_matches is false for an exit, which then leaves after finally.
        val guardExits = expression.getUserData(KtoxLoweringPass.PASSES_NON_LOCAL_EXITS) == true
        val lastIsCatchAll = hasCatch && isCatchAllType(catchTypeName(catches.last())) && !guardExits
        val needsUnhandledFlag = hasCatch && !lastIsCatchAll && !catchesInClosure
        if (needsUnhandledFlag) writer.line("local __handled = true")

        if (catchesInClosure) {
            emitCatchClosure(expression, context, implicitReturn)
        } else if (hasCatch) {
            writer.beginBlock("if not __ok then")
            if (catches.size == 1 && lastIsCatchAll) {
                val catch = catches[0]
                writer.line("local ${catch.catchParameter?.name ?: "_"} = ktox_exception_wrap(__r)")
                catch.catchBody?.let { emitCatchBody(it, context, implicitReturn) }
            } else {
                catches.forEachIndexed { i, catch ->
                    val typeName = catchTypeName(catch)
                    val trailingCatchAll = isCatchAllType(typeName) && i == catches.size - 1 && !guardExits
                    if (i == 0) {
                        writer.beginBlock("if ktox_exception_matches(__r, \"$typeName\") then")
                    } else {
                        writer.dedent()
                        writer.line(
                            if (trailingCatchAll) "else" else "elseif ktox_exception_matches(__r, \"$typeName\") then",
                        )
                        writer.indent()
                    }
                    writer.line("local ${catch.catchParameter?.name ?: "_"} = ktox_exception_wrap(__r)")
                    catch.catchBody?.let { emitCatchBody(it, context, implicitReturn) }
                }
                if (needsUnhandledFlag) {
                    writer.dedent()
                    writer.line("else")
                    writer.indent()
                    writer.line("__handled = false")
                }
                writer.endBlock()
            }
            writer.endBlock()
        }

        // finally block always runs — BEFORE any re-raise or propagated return leaves.
        expression.finallyBlock?.let {
            transpile(it.finalExpression, context)
        }

        // Uncaught (no catch) or unmatched (no clause matched) errors re-raise after cleanup.
        if (hasFinally && !hasCatch) {
            writer.beginBlock("if not __ok then")
            writer.line("error(__r, 0)")
            writer.endBlock()
        }
        if (needsUnhandledFlag) {
            writer.beginBlock("if not __ok and not __handled then")
            writer.line("error(__r, 0)")
            writer.endBlock()
        }
        // An error raised in a catch, or one no clause matched, re-raises after cleanup too.
        if (catchesInClosure) {
            writer.beginBlock("if not __cok then")
            writer.line("error(__cr, 0)")
            writer.endBlock()
        }

        // A catch's value, held until finally ran.
        if (implicitReturn && hasCatch && !catchesInClosure) {
            writer.beginBlock("if __v ~= nil then")
            writer.line(if (selfInsideOuterTry) "return {__v[1]}" else "return __v[1]")
            writer.endBlock()
        }

        // Return propagation (#17): a direct return produced a marker table, and so does a loop jump
        // leaving a pcall region. Catches run in their closure hand theirs out through `__cr`.
        if (catchesInClosure) {
            val catchBodies = catches.mapNotNull { it.catchBody }
            val catchReturns =
                catchBodies.any { body ->
                    body.holdsReturn() ||
                        (implicitReturn && ((body as? KtBlockExpression)?.statements?.lastOrNull() ?: body).isValueTail())
                }
            emitMarkerEpilogue("__cok", "__cr", catchBodies, catchReturns, selfInsideOuterTry)
        }
        emitMarkerEpilogue("__ok", "__r", listOf(expression.tryBlock), propagatesReturn, selfInsideOuterTry)
    }

    /**
     * The catch clauses of a try that also has a finally, run in a pcall closure (`__cok, __cr`) so that
     * every way out of a catch passes finally first. An error no clause matches is raised again inside
     * the closure and leaves the same way.
     */
    private fun emitCatchClosure(
        expression: KtTryExpression,
        context: TranspilerContext,
        implicitReturn: Boolean,
    ) {
        val catches = expression.catchClauses
        val guardExits = expression.getUserData(KtoxLoweringPass.PASSES_NON_LOCAL_EXITS) == true
        writer.line("local __cok, __cr = true, nil")
        writer.beginBlock("if not __ok then")
        writer.beginBlock("__cok, __cr = pcall(function()")
        val inner = writer.createInnerWriter()
        val innerTranspiler = makeInner(inner)
        // #142: context-routed statements must follow the clauses into the inner writer.
        val innerContext = context.makeInner(inner, innerTranspiler)

        fun clause(catch: org.jetbrains.kotlin.psi.KtCatchClause) {
            inner.line("local ${catch.catchParameter?.name ?: "_"} = ktox_exception_wrap(__r)")
            val body = catch.catchBody ?: return
            val statements = (body as? KtBlockExpression)?.statements ?: listOf(body)
            val value = statements.lastOrNull()?.takeIf { implicitReturn && it.isValueTail() }
            if (value == null) {
                innerTranspiler.transpile(body, innerContext)
            } else {
                statements.dropLast(1).forEach { innerTranspiler.transpile(it, innerContext) }
                inner.line("return {${innerTranspiler.asExpression(value, innerContext)}}")
            }
        }

        if (catches.size == 1 && isCatchAllType(catchTypeName(catches[0])) && !guardExits) {
            clause(catches[0])
        } else {
            catches.forEachIndexed { i, catch ->
                val typeName = catchTypeName(catch)
                if (i == 0) {
                    inner.beginBlock("if ktox_exception_matches(__r, \"$typeName\") then")
                } else {
                    inner.dedent()
                    val trailingCatchAll = isCatchAllType(typeName) && i == catches.size - 1 && !guardExits
                    inner.line(if (trailingCatchAll) "else" else "elseif ktox_exception_matches(__r, \"$typeName\") then")
                    inner.indent()
                }
                clause(catch)
            }
            if (guardExits || !isCatchAllType(catchTypeName(catches.last()))) {
                inner.dedent()
                inner.line("else")
                inner.indent()
                inner.line("error(__r, 0)")
            }
            inner.endBlock()
        }
        writer.raw(inner.toString())
        writer.endBlock("end)")
        writer.endBlock()
    }

    /**
     * What leaves the pcall region [blocks] ran in ([ok], [result]): a direct return's marker, returned
     * here, and each loop jump's — performed when no other region lies between this one and the loop,
     * handed on otherwise.
     */
    private fun emitMarkerEpilogue(
        ok: String,
        result: String,
        blocks: List<KtExpression>,
        propagatesReturn: Boolean,
        selfInsideOuterTry: Boolean,
    ) {
        val loopJumps =
            blocks
                .flatMap { block ->
                    PsiTreeUtil
                        .findChildrenOfType(block, org.jetbrains.kotlin.psi.KtExpressionWithLabel::class.java)
                        .filter { it is KtBreakExpression || it is KtContinueExpression }
                        .mapNotNull { jump ->
                            val crossed = jump.tryBlocksLeftForLoop()
                            if (crossed.none { it === block }) return@mapNotNull null
                            val action = if (crossed.last() === block) loopJumpStatement(jump) else "return $result"
                            loopJumpMarker(jump) to action
                        }
                }.distinctBy { it.first }
        if (!propagatesReturn && loopJumps.isEmpty()) return
        writer.beginBlock("if $ok and $result ~= nil then")
        for ((marker, action) in loopJumps) {
            writer.line("if $result.__ktox_jump == \"$marker\" then $action end")
        }
        if (propagatesReturn) writer.line(if (selfInsideOuterTry) "return {$result[1]}" else "return $result[1]")
        writer.endBlock()
    }

    /** A catch clause's body; when [implicitReturn], its last expression is held in `__v` for the epilogue. */
    private fun emitCatchBody(
        body: KtExpression,
        context: TranspilerContext,
        implicitReturn: Boolean,
    ) {
        val statements = (body as? KtBlockExpression)?.statements ?: listOf(body)
        val value = statements.lastOrNull()?.takeIf { implicitReturn && it.isValueTail() }
        if (value == null) {
            transpile(body, context)
            return
        }
        statements.dropLast(1).forEach { transpile(it, context) }
        writer.line("__v = {${transpileExpression(value, context)}}")
    }

    /** Simple name of a catch clause's declared exception type. */
    private fun catchTypeName(catch: org.jetbrains.kotlin.psi.KtCatchClause): String =
        catch.catchParameter
            ?.typeReference
            ?.text
            ?.substringBefore('<')
            ?.substringAfterLast('.')
            ?.trimEnd('?')
            ?.trim() ?: "Exception"

    /**
     * `Throwable` catches every lua error, typed and plain-string alike. `Exception` does not: an Error (what `TODO()`
     * throws) passes it, so its clause asks ktox_exception_matches like any other.
     */
    private fun isCatchAllType(typeName: String): Boolean = typeName == "Throwable"

    /**
     * Expression-position try/catch (`val x = try { … } catch (…) { -1 }`): a pcall IIFE that
     * yields the try body's last expression, or the FIRST MATCHING catch clause's value, and
     * re-raises unmatched errors (KTOX-ISSUES #18 — this shape previously failed loudly).
     */
    override fun transpileTryAsExpression(
        e: KtTryExpression,
        context: TranspilerContext,
    ): String {
        val body = LuaWriter()
        val inner = makeInner(body)
        // #142: context-routed statements must follow the body into the inner writer.
        val innerContext = context.makeInner(body, inner)

        body.beginBlock("local __ok, __r = pcall(function()")
        emitStatementsWithTailReturn(inner, body, e.tryBlock, innerContext, wrapTail = true)
        body.endBlock("end)")
        val finallyBlock = e.finallyBlock
        if (finallyBlock == null) {
            body.beginBlock("if __ok then")
            body.line("return __r[1]")
            body.endBlock()
            for (catch in e.catchClauses) {
                val typeName = catchTypeName(catch)
                body.beginBlock("if ktox_exception_matches(__r, \"$typeName\") then")
                body.line("local ${catch.catchParameter?.name ?: "_"} = ktox_exception_wrap(__r)")
                catch.catchBody?.let { catchBody ->
                    emitStatementsWithTailReturn(inner, body, catchBody, innerContext, wrapTail = false)
                }
                body.endBlock()
            }
            body.line("error(__r, 0)")
            return "(function()\n${body.toString().trimEnd()}\nend)()"
        }
        // With a finally, the value is settled first and leaves after finally has run. The catch clauses
        // run in a pcall of their own, so an error raised in one reaches finally too. (This form returned
        // straight out of its pcall and never emitted the finally at all.)
        if (e.catchClauses.isNotEmpty()) {
            body.beginBlock("if not __ok then")
            body.line("local __err = __r")
            body.beginBlock("__ok, __r = pcall(function()")
            for (catch in e.catchClauses) {
                val typeName = catchTypeName(catch)
                body.beginBlock("if ktox_exception_matches(__err, \"$typeName\") then")
                body.line("local ${catch.catchParameter?.name ?: "_"} = ktox_exception_wrap(__err)")
                catch.catchBody?.let { catchBody ->
                    emitStatementsWithTailReturn(inner, body, catchBody, innerContext, wrapTail = true)
                }
                body.endBlock()
            }
            body.line("error(__err, 0)")
            body.endBlock("end)")
            body.endBlock()
        }
        inner.transpile(finallyBlock.finalExpression, innerContext)
        body.beginBlock("if not __ok then")
        body.line("error(__r, 0)")
        body.endBlock()
        body.line("return __r[1]")
        return "(function()\n${body.toString().trimEnd()}\nend)()"
    }

    /** Emits a block's statements, turning the LAST one into the closure's return value. */
    private fun emitStatementsWithTailReturn(
        inner: LuaExpressionTranspiler,
        target: LuaWriter,
        block: KtExpression,
        context: TranspilerContext,
        wrapTail: Boolean,
    ) {
        val statements = (block as? KtBlockExpression)?.statements ?: listOf(block)
        statements.dropLast(1).forEach { inner.transpile(it, context) }
        val last = statements.lastOrNull()
        if (last == null) {
            target.line(if (wrapTail) "return {}" else "return nil")
            return
        }
        val value = inner.asExpression(last, context)
        target.line(if (wrapTail) "return {$value}" else "return $value")
    }

    /**
     * Transpiles a generic expression as a statement.
     * Example: `foo()` -> `foo()`
     */
    override fun transpileGenericStatement(
        expression: KtExpression,
        context: TranspilerContext,
    ) {
        if (expression is KtBinaryExpression && expression.operationToken == KtTokens.EQ) {
            val left = expression.left
            if (left is KtArrayAccessExpression) {
                val arrayExpr = left.arrayExpression
                // Indexed store on a SINGLETON OBJECT declaring `operator fun set` (#160):
                // route through the operator — a raw bracket write lands on the object's own
                // table while the declared get/set read a backing field, so lookups miss.
                objectIndexOperatorTarget(arrayExpr, "set")?.let { obj ->
                    val sep = if (obj.superTypeListEntries.isEmpty()) "." else ":"
                    val indices = left.indexExpressions.joinToString(", ") { transpileExpression(it, context) }
                    val right = transpileExpression(expression.right, context)
                    writer.line("${obj.name}${sep}set($indices, $right)")
                    return
                }
                val varType =
                    (arrayExpr as? KtNameReferenceExpression)?.let { ref ->
                        ref.resolveLocalVariableType(ref.getReferencedName())
                    } ?: (arrayExpr as? KtThisExpression)?.let { "this" }

                val resolvedVarType =
                    varType ?: if (arrayExpr is KtNameReferenceExpression) {
                        val thisType = ownerClass?.name
                        if (thisType != null) {
                            // Check if thisType has a property with the same name as the reference
                            val hasProperty =
                                ownerClass.declarations.any {
                                    it is KtProperty &&
                                        it.name == arrayExpr.getReferencedName()
                                }
                            if (hasProperty) {
                                // We need to find the type of that property.
                                // For simplicity in this transpiler, we'll try to resolve it from the class body.
                                ownerClass
                                    .declarations
                                    .filterIsInstance<KtProperty>()
                                    .find { it.name == arrayExpr.getReferencedName() }
                                    ?.let { prop ->
                                        val typeText =
                                            prop.typeReference?.text
                                                ?: (prop.initializer as? KtCallExpression)?.calleeExpression?.text
                                        typeText?.substringBefore("<")?.substringBefore("?")?.trim()
                                    }
                            } else {
                                null
                            }
                        } else {
                            null
                        }
                    } else {
                        null
                    }

                val arr = transpileExpression(arrayExpr, context)
                val indices = left.indexExpressions.joinToString(", ") { transpileExpression(it, context) }
                val right = transpileExpression(expression.right, context)

                if (resolvedVarType != null && "set" in (
                        operatorOverloadClasses[resolvedVarType]
                            ?: emptySet()
                    )
                ) {
                    writer.line("$arr:set($indices, $right)")
                    return
                }

                // An indexed WRITE on a map whose KEY compares structurally lands on the
                // EXISTING key — the raw bracket write grew a second identity-keyed entry.
                if (left.indexExpressions.size == 1) {
                    keyComparerExpression(arrayExpr, fileTranspiler?.resolution)?.let { eq ->
                        writer.line("ktox_put($arr, $indices, $right, $eq)")
                        return
                    }
                }

                // Use Lua assignment syntax if not an operator overload.
                // We use indices joined with '][' for multi-dimensional support.
                val indexText = left.indexExpressions.joinToString("][") { transpileExpression(it, context) }
                writer.line("$arr[$indexText] = $right")
                return
            }
        }
        val text = transpileExpression(expression, context)
        if (text.isNotEmpty()) writer.line(text)
    }

    /**
     * Transpiles a `this` expression.
     * Example: `this` -> `self` in an instance (class) context; in a singleton `object`,
     * members are DOT-emitted with no self parameter, so an explicit `this.member` must
     * render as `Object.member` — a literal `self` there is a nil global read.
     */
    // The default Random as a value: the runtime's ktox_random module, whose members take an instance call too.
    override fun defaultRandomValue(element: KtExpression): String = "ktox_random"

    override fun transpileThis(
        e: KtThisExpression,
        context: TranspilerContext,
    ): String {
        // A `this@Outer` the lowering spelled for a bare member call bound through an OUTER
        // declaration's receiver: that declaration's own receiver where this emitter IS the
        // declaration, else the alias the enclosing object expression captured it under —
        // whatever block rebinds `this` around the call.
        e.getUserData(KtoxLoweringPass.THIS_TARGET)?.let { return outerThisReference(it) }
        // A RECEIVER-BINDING scope lambda, or a receiver lambda of the user's own, rebinds
        // `this` to its receiver: every lua shape (`ktox_apply`/`ktox_safe_call`/inline
        // run/with, `function(self, ...)` for a `T.() -> R` literal) binds it as the `self`
        // param — the enclosing-object table name would target the WRONG object (#104:
        // `abilityIndex = slot - 1` inside apply emitted `GameMode.SetAbilityIndex`).
        return if (e.rebindsThis()) rebindingAlias(e.thisRebindingDepth(), e) else implicitReceiver
    }

    /**
     * How [target]'s `this` is reached from the declaration this emitter renders: the implicit
     * receiver itself (`self`, or a singleton's table) when that declaration IS the target — a
     * receiver lambda in between keeps `self` for the class, its own receiver aliased by depth —
     * else the upvalue an enclosing object expression captured it under
     * ([KtExpressionTranspiler.outerThisAlias]; see [transpileObjectLiteral]).
     */
    private fun outerThisReference(target: KtClassOrObject): String =
        if (target === ownerClass) implicitReceiver else KtExpressionTranspiler.outerThisAlias(target)

    /**
     * The name a rebinding lambda's receiver is bound under, [depth] blocks deep
     * ([thisRebindingDepth]). `self` is Lua's idiom and stays wherever nothing else answers to it
     * — a top-level function, a singleton object's member. Inside an instance method or an
     * extension body `self` IS the enclosing receiver, which the block's bare outer-member
     * accesses keep naming (`apply { mark(x) }` in a class calls the class's `mark` — bound as
     * `self`, the block's receiver hijacked it), so there the receiver takes a depth-unique
     * alias; nested blocks alias by depth everywhere.
     */
    internal fun rebindingAlias(
        depth: Int,
        at: KtElement,
    ): String {
        val outerSelf =
            staticObjectName == null &&
                (
                    ownerClass != null ||
                        PsiTreeUtil.getParentOfType(at, KtNamedFunction::class.java)?.receiverTypeReference != null
                )
        return if (!outerSelf && depth <= 1) "self" else "__this$depth"
    }

    /** The alias for the receiver of [lambda]'s own body — one block deeper than the lambda sits. */
    private fun rebindingAliasInside(lambda: KtLambdaExpression): String = rebindingAlias(1 + lambda.thisRebindingDepth(), lambda)

    /**
     * Transpiles a parenthesized expression.
     * Example: `(a + b)` -> `(a + b)`
     */
    override fun transpileParenthesized(
        e: KtParenthesizedExpression,
        context: TranspilerContext,
    ): String = "(${transpileExpression(e.expression, context)})"

    /**
     * An object EXPRESSION. One that inherits something (or carries an init block) is CONSTRUCTED
     * and its own members laid over the result, exactly as a named `object X : Base(21)` is (see
     * [LuaObjectTranspiler], which explains why a bare literal was wrong); one with nothing to
     * inherit stays a plain table — the engine options-bag idiom
     * (`ExecuteOrderFromTable(object : ExecuteOrderOptions { … })` must arrive as the declared
     * keys and nothing else). Core owns the gate ([inheritsAnything]) and the member validation,
     * so both backends split — and reject — identically.
     */
    /** An object with nothing but its identity (core's PLAIN_OBJECT): the runtime's, equal only to itself. */
    override fun transpilePlainObject(
        e: KtExpression,
        context: TranspilerContext,
    ): String = "ktox_object()"

    override fun transpileObjectLiteral(
        e: KtObjectLiteralExpression,
        context: TranspilerContext,
    ): String {
        val declaration = e.objectDeclaration
        val resolveClass = { simple: String -> resolveSourceSymbol(simple) as? KtClassOrObject }
        // One whose initializers read the object itself is built in order too (core's OBJECT_LITERAL_BUILT_IN_ORDER).
        val constructed =
            declaration.inheritsAnything(resolveClass) { resolveSourceSymbols(it) } ||
                declaration.body?.anonymousInitializers.orEmpty().isNotEmpty() ||
                e.getUserData(KtoxLoweringPass.OBJECT_LITERAL_BUILT_IN_ORDER) == true
        e.validateObjectExpressionMembers(resolveClass, constructed)
        val literal =
            if (!constructed) {
                transpileObjectTable(e, context)
            } else {
                val luaContext =
                    context as? LuaFileTranspiler.LuaTranspilerContext
                        ?: throw KtoxUnsupportedException(
                            "object expression with a supertype needs the file transpiler's context to " +
                                "construct its base — none was available here",
                        )
                transpileObjectInstance(e, luaContext)
            }
        // The OUTER receivers the object's members reach through (`this@Outer.name(...)`, the
        // lowering's [KtoxLoweringPass.CAPTURED_OUTER_THIS]): inside a member `self` is the
        // object's own, so each outer instance is taken as an upvalue here, where it is still in
        // scope — under the alias the members read it by.
        val captured = e.getUserData(KtoxLoweringPass.CAPTURED_OUTER_THIS).orEmpty()
        if (captured.isEmpty()) return literal
        val aliases = captured.joinToString(", ") { KtExpressionTranspiler.outerThisAlias(it) }
        val receivers = captured.joinToString(", ") { outerThisReference(it) }
        return "(function($aliases) return $literal end)($receivers)"
    }

    /**
     * An object expression with nothing to inherit — a table of its members, which is also the shape an
     * @NativeName-keyed engine options bag has to keep, under the runtime's object class (`ktox_object`), which
     * adds no key: it makes the object equal only to itself, or to what its own equals override says, where a
     * metatable-less table compared field by field. Property initializers transpile in the
     * ENCLOSING context on purpose: a table constructor evaluates its values in the surrounding
     * scope, so an enclosing member read there is correct as-is.
     */
    private fun transpileObjectTable(
        e: KtObjectLiteralExpression,
        context: TranspilerContext,
    ): String {
        val declarations = e.objectDeclaration.declarations
        if (declarations.isEmpty()) return "ktox_object()"

        val indent = writer.indentOf(writer.currentIndent)
        val innerIndent = writer.indentOf(writer.currentIndent + 1)
        val parts = mutableListOf<String>()

        for (decl in declarations) {
            when (decl) {
                is KtNamedFunction -> {
                    val name = emittedObjectMemberName(decl) ?: continue
                    parts.add("$innerIndent$name = ${objectMemberFunction(decl, e, context)}")
                    // Its equals override is the equality `==` asks for (see ktox_Object).
                    if (decl.isEqualsOverride()) parts.add("${innerIndent}__ktox_equals = true")
                }

                is KtProperty -> {
                    // A getter-only property is its accessor, which every read of it calls.
                    if (decl.getter?.bodyExpression != null) {
                        parts.add("$innerIndent${objectGetterName(decl)} = ${objectMemberGetter(decl, e, context)}")
                        continue
                    }
                    // Key honors @NativeName via core's shared resolver (same as the JS target), so a
                    // native arg table — e.g. ExecuteOrderFromTable(object : ExecuteOrderOptions { … })
                    // — gets the engine's keys (`OrderType = …`), not the bare Kotlin names.
                    val key = objectLiteralPropertyKey(decl, e)
                    val value =
                        if (decl.initializer != null) {
                            transpileExpression(decl.initializer, context)
                        } else {
                            "nil"
                        }
                    parts.add("$innerIndent$key = $value")
                    // The accessor an accessor-read interface property is read through (core's LITERAL_ACCESSOR).
                    if (decl.getUserData(KtoxLoweringPass.LITERAL_ACCESSOR) == true) {
                        parts.add("$innerIndent${objectGetterName(decl)} = function(self) return ${luaDot("self", key)} end")
                    }
                }

                else -> {
                    Unit
                }
            }
        }

        if (parts.isEmpty()) return "ktox_object()"
        return "ktox_object({\n${parts.joinToString(",\n")},\n$indent})"
    }

    /**
     * An object expression that inherits something — built by the base constructor (or a fresh
     * table for an interface-only one), then its own members, its interface names and the
     * materialized interface defaults laid over it, and returned. A bare table carried no base
     * state, no base method and no interface name: `o.twice()` was a nil call and every `is`
     * against the supertype false, silently.
     *
     * The instance local is named `self` because that is the implicit receiver a member body
     * already renders: a property INITIALIZER that reads a sibling member resolves to this table,
     * and inside a method body `self` is that method's own receiver parameter — the same table at
     * runtime. Safe ONLY because every body in here transpiles with the anonymous object as owner
     * (nothing inside can mean an enclosing `self`; core's capture validation rejected those) —
     * reverting the ownership without renaming the local would silently read the wrong object.
     */
    private fun transpileObjectInstance(
        e: KtObjectLiteralExpression,
        luaContext: LuaFileTranspiler.LuaTranspilerContext,
    ): String {
        val declaration = e.objectDeclaration
        val base = LuaClassTranspiler.superConstructorCall(declaration, luaContext)
        // The frontend's supertype closure — a classpath interface as much as a source one.
        val interfaces =
            KtoxAnalysis.implementedInterfaceNames(declaration)
                ?: declaration.implementedSourceInterfaceNames { resolveSourceSymbols(it) }
        val inner = writer.createInnerWriter().also { it.indent() }
        // The object's OWN declaration is the scope its members resolve in — see
        // [objectMemberFunction].
        val memberExpr = luaContext.fileTranspiler.makeExpression(declaration).makeInner(inner)
        val memberContext = luaContext.makeInner(inner, memberExpr)

        inner.line("local self = ${base ?: "ktox_object()"}")
        if (interfaces.isNotEmpty()) {
            inner.line("self.__ktox_interfaces = {${interfaces.joinToString(", ") { "\"$it\"" }}}")
        }
        for (decl in declaration.declarations) {
            when (decl) {
                is KtNamedFunction -> {
                    val name = emittedObjectMemberName(decl) ?: continue
                    inner.line("${luaDot("self", name)} = ${objectMemberFunction(decl, e, memberContext)}")
                    // An override whose roots emit under different names answers to every one.
                    for (alias in decl.memberAliases()) inner.line("${luaDot("self", alias)} = ${luaDot("self", name)}")
                    // Its equals override is the equality `==` asks for (see ktox_Object).
                    if (decl.isEqualsOverride()) inner.line("self.__ktox_equals = true")
                }

                is KtProperty -> {
                    // A getter-only property is its accessor, which every read of it calls.
                    if (decl.getter?.bodyExpression != null) {
                        inner.line("${luaDot("self", objectGetterName(decl))} = ${objectMemberGetter(decl, e, memberContext)}")
                        continue
                    }
                    // Written in declaration order into the SAME writer the value hoists into, so a
                    // value that needs statements gets them before the field it initialises.
                    val key = objectLiteralPropertyKey(decl, e)
                    val value = decl.initializer?.let { memberExpr.asExpression(it, memberContext) } ?: "nil"
                    inner.line("${luaDot("self", key)} = $value")
                    // The accessor an accessor-read interface property is read through (core's LITERAL_ACCESSOR).
                    if (decl.getUserData(KtoxLoweringPass.LITERAL_ACCESSOR) == true) {
                        inner.line("${luaDot("self", objectGetterName(decl))} = function(self) return ${luaDot("self", key)} end")
                    }
                }

                is KtAnonymousInitializer -> {
                    when (val body = decl.body) {
                        is KtBlockExpression -> memberExpr.transpileBlock(body, memberContext)
                        null -> Unit
                        else -> memberExpr.transpile(body, memberContext)
                    }
                }

                else -> Unit
            }
        }
        emitInterfaceDefaultMembers(declaration, "self", memberContext)
        inner.line("return self")
        return "(function()\n${inner.toString().trimEnd()}\n${writer.indentOf(writer.currentIndent)}end)()"
    }

    /**
     * The name an object-expression function member is emitted under, skipping the members core
     * never emits (inlined literals, suppressed definitions) — the object-literal face of the
     * resolution [com.isycat.ktox.core.KtFunctionTranspiler.transpile] applies everywhere else.
     */
    private fun emittedObjectMemberName(fn: KtNamedFunction): String? {
        if (fn.replaceReferencesWithLiteral() != null || fn.isDefinitionSuppressed()) return null
        if (fn.bodyExpression == null) return null
        return fn.objectExpressionMemberName { resolveSourceSymbol(it) as? KtClassOrObject }
    }

    /**
     * An object-literal function member as `function(self, …) … end`.
     *
     * Owned by the OBJECT, not the enclosing class: with the enclosing class as owner scope a bare
     * read of a sibling member was a nil global, a bare call a nil function, and `super.f()`
     * dispatched through the ENCLOSING declaration's base. The signature goes through the file
     * transpiler's builders so a defaulted or vararg parameter behaves as it does everywhere else
     * — the naive name join dropped the default and `add(1)` arithmetic'd against nil.
     */
    /** The accessor an object expression's getter-only [property] is read through. */
    private fun objectGetterName(property: KtProperty): String =
        property.declaredNativeName("get") ?: "get${(property.name ?: "_").replaceFirstChar { it.uppercaseChar() }}"

    /** An object expression's getter-only [property] as its accessor function, rendered as a member function is. */
    private fun objectMemberGetter(
        property: KtProperty,
        e: KtObjectLiteralExpression,
        context: TranspilerContext,
    ): String {
        val luaContext = context as LuaFileTranspiler.LuaTranspilerContext
        val ft = luaContext.fileTranspiler
        val outerWriter = context.writer as BaseTranspilerWriter
        val bodyWriter = outerWriter.createInnerWriter().also { it.indent() }
        val bodyExpr = ft.makeExpression(e.objectDeclaration).makeInner(bodyWriter)
        val bodyContext = luaContext.makeInner(bodyWriter, bodyExpr)
        when (val body = property.getter!!.bodyExpression) {
            is KtBlockExpression -> bodyExpr.transpile(body, bodyContext)
            null -> Unit
            else -> bodyWriter.line("return ${bodyExpr.asExpression(body, bodyContext)}")
        }
        val closingIndent = outerWriter.indentOf(outerWriter.currentIndent + 1)
        return "function(self)\n${bodyWriter.toString().trimEnd()}\n$closingIndent end"
    }

    private fun objectMemberFunction(
        fn: KtNamedFunction,
        e: KtObjectLiteralExpression,
        context: TranspilerContext,
    ): String {
        val luaContext =
            context as? LuaFileTranspiler.LuaTranspilerContext
                ?: throw KtoxUnsupportedException(
                    "object expression member '${fn.name}' needs the file transpiler's context for " +
                        "its parameter handling — none was available here",
                )
        val ft = luaContext.fileTranspiler
        val outerWriter = context.writer as BaseTranspilerWriter
        val declared = ft.buildParamList(fn)
        val params = if (declared.isEmpty()) "self" else "self, $declared"
        val bodyWriter = outerWriter.createInnerWriter().also { it.indent() }
        val bodyExpr = ft.makeExpression(e.objectDeclaration).makeInner(bodyWriter)
        // #142: context-routed statements must follow the body into the inner writer.
        val bodyContext = luaContext.makeInner(bodyWriter, bodyExpr)
        ft.buildParamDefaults(fn, bodyContext).takeIf { it.isNotEmpty() }?.lines()?.forEach { bodyWriter.line(it) }
        when (val body = fn.bodyExpression) {
            null -> Unit
            // An EXPRESSION body IS the return value. Transpiled as a statement it emitted a bare
            // `"x"` between `function(self)` and `end`, which lua does not parse — so an object
            // expression with one `= …` override took the whole file down with it.
            !is KtBlockExpression -> bodyWriter.line("return ${bodyExpr.asExpression(body, bodyContext)}")
            else -> bodyExpr.transpile(body, bodyContext)
        }
        val closingIndent = outerWriter.indentOf(outerWriter.currentIndent + 1)
        return "function($params)\n${bodyWriter.toString().trimEnd()}\n$closingIndent end"
    }

    /**
     * Transpiles a return expression.
     * Example: `return x` -> `return x`
     */
    override fun transpileReturn(
        e: KtReturnExpression,
        context: TranspilerContext,
    ): String {
        val value = e.returnedExpression
        // A return leaving an inlined lambda (core's NON_LOCAL_EXIT) is thrown, with this run's token of
        // the body it leaves; that body's landing returns the carried value.
        e.getUserData(KtoxLoweringPass.NON_LOCAL_EXIT)?.let { exit ->
            val payload = value?.let { ", v = ${transpileExpression(it, context)}" } ?: ""
            return "error({__ktox_exit = __ktox_exit${exit.targetId}$payload}, 0)"
        }
        // A return DIRECTLY inside a try body executes inside the pcall CLOSURE — the value leaves
        // in a marker table that transpileTry re-raises as a REAL return of the enclosing function
        // (KTOX-ISSUES #17: the bare return silently returned from the closure only).
        val wrapForTry = e.nearestPcallTryBlock() != null
        // Lua requires `return` to be the LAST statement of its block, and a loop that also
        // `continue`s carries a `::continue::` label written AFTER its body — so an early return
        // there emitted `return` with the label behind it, and the whole FILE failed to load
        // (KTOX-ISSUES #211); so did a return ahead of unreachable statements. `do return end` is a
        // plain statement, legal anywhere in a block, and is the standard lua idiom for exactly this.
        val wrapInDo = isFollowedInItsBlock(e)

        fun render(payload: String?): String {
            val statement =
                when {
                    wrapForTry -> "return {${payload.orEmpty()}}"
                    payload == null -> "return"
                    else -> "return $payload"
                }
            return if (wrapInDo) "do $statement end" else statement
        }

        return render(value?.let { transpileExpression(it, context) })
    }

    /**
     * Transpiles a throw expression.
     * A Kotlin STDLIB exception constructor has no Lua class to `:new` — it lowers to a typed
     * error VALUE (`error(ktox_exception("IllegalStateException", msg, {supertypes}))`) that
     * catch clauses type-match. User exception classes throw their transpiled instances.
     */
    override fun transpileThrow(
        e: KtThrowExpression,
        context: TranspilerContext,
    ): String {
        val thrown = e.thrownExpression!!
        // Built as the value it is by the construction (core's STDLIB_EXCEPTION_ARGUMENTS), cause and all.
        if (thrown is KtCallExpression && thrown.getUserData(KtoxLoweringPass.STDLIB_EXCEPTION_ARGUMENTS) != null) {
            return "error(${transpileExpression(thrown, context)})"
        }
        if (thrown is KtCallExpression) {
            val callee = (thrown.calleeExpression as? KtNameReferenceExpression)?.getReferencedName()
            val supertypes = callee?.let { KotlinMetadata.EXCEPTION_SUPERTYPES[it] }
            if (callee != null && supertypes != null) {
                val message =
                    thrown.valueArguments
                        .firstOrNull()
                        ?.getArgumentExpression()
                        ?.let { transpileExpression(it, context) } ?: "nil"
                val supersTable = supertypes.joinToString(", ") { "$it = true" }
                return "error(ktox_exception(\"$callee\", $message, {$supersTable}))"
            }
        }
        return "error(${transpileExpression(thrown, context)})"
    }

    /**
     * Transpiles a binary expression with type RHS.
     *
     * `as` is a TYPE-ONLY cast (`x as String` -> `x`): on an erased target it exists for shape
     * casts (interfaces, engine externs, generic containers) and must not add runtime checks.
     *
     * `as?` has RUNTIME semantics in Kotlin (nil on mismatch) and used to silently drop the check
     * (KTOX-ISSUES #10) — it now guards every CHECKABLE type: lua-primitive types via
     * `ktox_as_type`, and transpiled source classes AND INTERFACES via `ktox_as_instance`
     * (implementors record their transitive interface closure, so a marker check is exact —
     * #176). Extern and generic-container targets keep the type-only pass-through.
     */
    override fun transpileBinaryWithTypeRHS(
        e: KtBinaryExpressionWithTypeRHS,
        context: TranspilerContext,
    ): String {
        val left = transpileExpression(e.left, context)
        // CORE classified the cast; erased targets keep the pass-through (KTOX-ISSUES #10).
        e.getUserData(KtoxLoweringPass.REIFIED_TYPE_CHECK)?.let { return "ktox_as_reified($left, $it)" }
        e.getUserData(KtoxLoweringPass.SAFE_CAST_PRIMITIVE)?.let { kind ->
            return "ktox_as_type($left, \"$kind\")"
        }
        // Against an enum (core's ENUM_TYPE_CHECK), whose entries the runtime's check knows by the enum's own table.
        e.getUserData(KtoxLoweringPass.ENUM_TYPE_CHECK)?.let { enum ->
            return "ktox_as_instance($left, $enum)"
        }
        e.getUserData(KtoxLoweringPass.SAFE_CAST_CLASS)?.let { cls ->
            return "ktox_as_instance($left, $cls)"
        }
        // Against a class the runtime defines (core's NATIVE_CLASS_CHECK): the runtime's class of that name.
        e.getUserData(KtoxLoweringPass.NATIVE_CLASS_CHECK)?.let { return "ktox_asNative($left, \"$it\")" }
        e.getUserData(KtoxLoweringPass.SAFE_CAST_INTERFACE)?.let { iface ->
            val enums = e.getUserData(KtoxLoweringPass.ENUM_IMPLEMENTORS).orEmpty().joinToString("") { ", $it" }
            return "ktox_as_instance($left, $iface$enums)"
        }
        // A plain `as` to a built-in kind THROWS on a mismatch (core's CHECKED_CAST_PRIMITIVE): it used to answer the
        // value unchecked. A cast to a class stays the pass-through core leaves it (see KtoxLoweringPass.classifySafeCast).
        val nullable = e.getUserData(KtoxLoweringPass.CHECKED_CAST_NULLABLE) == true
        e.getUserData(KtoxLoweringPass.CHECKED_CAST_PRIMITIVE)?.let { kind ->
            return "ktox_cast($left, \"$kind\", $nullable)"
        }
        return left
    }

    /**
     * A `(`-led statement wraps in `do … end`: the core default's leading `;` is a parse error
     * as the FIRST statement of a lua 5.1 block ("unexpected symbol near ';'" from the engine's
     * VM — the luaj gate tolerates it, which is how it reached a live client), while the do-wrap
     * is unambiguous and legal in every position.
     */
    override fun guardLeadingParenStatement(rendered: String): String = "do $rendered end"

    /** A lateinit slot is a nil field until assigned. */
    override fun transpileLateinitCheck(
        holder: String,
        field: String,
        receiver: KtExpression?,
    ): String = "($holder.$field ~= nil)"

    /**
     * A `fun interface` object is a table whose method runs the function (`ktox_sam`, ktox-lib.lua). The interface's
     * default members are laid onto it the way an object expression's are ([transpileObjectInstance]).
     */
    override fun samConversion(
        function: String,
        conversion: com.isycat.ktox.core.SamConversion,
        element: KtExpression,
        context: TranspilerContext,
    ): String {
        // Kotlin's Comparator (core's COMPARATOR_CONVERSION): the runtime's comparator value, which carries thenBy and
        // reversed and which sortedWith and friends call.
        if (conversion.interfaceFqn == "kotlin.Comparator") return "ktox_comparator($function)"
        val interfaces = conversion.interfaces.joinToString(", ", "{", "}") { "\"$it\"" }
        val sam = "ktox_sam($function, \"${conversion.method}\", ${conversion.varargIndex}, $interfaces)"
        val declaration = conversion.declaration
        val luaContext = context as? LuaFileTranspiler.LuaTranspilerContext
        if (!conversion.defaultMembers || declaration == null || luaContext == null) return sam
        val inner = writer.createInnerWriter().also { it.indent() }
        val memberExpr = luaContext.fileTranspiler.makeExpression(declaration).makeInner(inner)
        val memberContext = luaContext.makeInner(inner, memberExpr)
        inner.line("local self = $sam")
        emitInterfaceDefaultMembers(declaration, "self", memberContext)
        inner.line("return self")
        return "(function()\n${inner.toString().trimEnd()}\n${writer.indentOf(writer.currentIndent)}end)()"
    }

    /**
     * A lua function may return several values, and lua passes every one on where a call is the last argument of
     * another call or what a function returns. Parentheses keep the first: a Kotlin call has one value. A local's
     * initializer (`local x = f()`) keeps one already, and so does a rendering lua already parenthesized (a native
     * metamethod rendered as its operator).
     */
    /** Kotlin's numeric comparison: ktox-lib's own, which answers -1, 0 or 1 as the JVM's does. */
    /**
     * A numeric type's constant, written as lua holds numbers: doubles, so a NaN and the infinities come from
     * ktox_math, which builds them arithmetically (Lua 5.1 has no literal for either). A Char is a STRING here, so the
     * code points a Char's bounds name have no character to stand for them.
     */
    override fun numericTypeConstant(
        constant: com.isycat.ktox.core.NumericTypeConstant,
        element: org.jetbrains.kotlin.psi.KtExpression,
    ): String =
        when (constant.value) {
            com.isycat.ktox.core.KotlinMetadata.NAN_SENTINEL -> "ktox_math.NaN"
            com.isycat.ktox.core.KotlinMetadata.INF_SENTINEL -> "ktox_math.INF"
            com.isycat.ktox.core.KotlinMetadata.NEGINF_SENTINEL -> "-ktox_math.INF"
            else -> super.numericTypeConstant(constant, element)
        }

    /**
     * A lua number is a double, so a Kotlin Float has to be rounded back to 24 bits after every operation the way
     * Kotlin's own does — `ktox_fround` is that rounding, written without any bit access lua 5.1 does not have.
     */
    override fun roundedToFloat(
        rendered: String,
        element: KtExpression,
        context: TranspilerContext,
    ): String = "ktox_fround($rendered)"

    // A lua table cannot hold a nil, so a null element IS a value here: ktox_null, put in on the way to a slot and
    // taken out on the way back. A `null` written out in the source is the sentinel itself rather than a boxed nil.
    override fun heldInASlot(
        rendered: String,
        element: KtExpression,
        context: TranspilerContext,
    ): String = if (rendered == "nil") "ktox_null" else "ktox_box($rendered)"

    override fun readFromASlot(
        rendered: String,
        element: KtExpression,
        context: TranspilerContext,
    ): String = "ktox_unbox($rendered)"

    // A builder's block runs in a coroutine (lua's suspension is the call stack's own, so a yield anywhere in the block
    // suspends it), and each yield is the coroutine's.
    override fun transpileSequenceBuilder(
        e: KtCallExpression,
        kind: String,
        block: KtLambdaExpression,
        context: TranspilerContext,
    ): String = "ktox_${kind}Builder(${transpileLambda(block, context)})"

    override fun transpileSequenceYield(
        e: KtCallExpression,
        kind: String,
        value: KtExpression,
        nested: Boolean,
        context: TranspilerContext,
    ): String = "ktox_$kind(${transpileExpression(value, context)})"

    // A lua function answering Unit returns nothing: where its value is read, the runtime's Unit object answers.
    override fun unitValue(
        rendered: String,
        element: KtExpression,
        context: TranspilerContext,
    ): String = "ktox_unit($rendered)"

    override fun unitObject(
        element: KtExpression,
        context: TranspilerContext,
    ): String = "ktox_Unit"

    // A set is the array a list is, and the runtime remembers which arrays are sets: what a set's own functions
    // answer is marked where it is made, and anything else that answers a set is marked here.
    override fun answeredSet(
        rendered: String,
        element: KtExpression,
        context: TranspilerContext,
    ): String = if (MARKED_WHERE_MADE.containsMatchIn(rendered)) rendered else "ktox_markSet($rendered)"

    // A list and a set are both array tables, read alike; any other Iterable - a program's own class, a sequence's
    // asIterable() - is walked through its iterator into the list the standard library's function reads.
    override fun eitherCollectionAsList(
        rendered: String,
        element: KtExpression,
        context: TranspilerContext,
    ): String = "ktox_iterableAsList($rendered)"

    // A table answers its own members; an entry of one of the enums is answered by what the enum declared for it.
    override fun enumEntrySelf(
        rendered: String,
        enums: List<String>,
        element: KtExpression,
        context: TranspilerContext,
    ): String = "ktox_enum_self($rendered, ${enums.joinToString(", ")})"

    /** The boundary expressions already warned about: an expression can be rendered more than once. */
    private val warnedNullBoundaries = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<KtExpression, Boolean>())

    // The sentinel is complete inside the emitted program and unknown outside it: a table the engine built has no
    // null slot at all, and a table handed to the engine carries the sentinel where it expects nothing. Both look
    // like a perfectly good table at run time, so the author is told at transpile time, at the line.
    override fun nullBoundary(
        boundary: com.isycat.ktox.core.NullBoundary,
        element: KtExpression,
        context: TranspilerContext,
    ) {
        if (!warnedNullBoundaries.add(element)) return
        val type = boundary.type
        val what =
            when (boundary.kind) {
                "asserts" ->
                    "`${element.text}` says a table holds nulls. A lua table cannot hold a nil: if this table is the " +
                        "engine's, an absent slot is not an element in it - `size` does not count it, iteration skips " +
                        "it and `filterNotNull` finds nothing - so read it by key. If it is ktox's own, a null in it is " +
                        "a value ktox stores and reads back; accept the cast with @Suppress(\"UNCHECKED_CAST\")."
                "seeks" ->
                    "`${element.text}` looks for nulls in a table that came in through a cast or a native call. A lua " +
                        "table the engine built has no null slot at all - an absent slot is not an element - so there " +
                        "is nothing here to find, and its `size` was already blind to them. Only a table ktox built " +
                        "holds a null this can see."
                else ->
                    "$type is handed to a native call. A null in it is ktox's own sentinel, a table, which the " +
                        "receiver cannot read as a missing value. Map every null to something the receiver " +
                        "understands before handing it over."
            }
        com.isycat.ktox.core.KtoxDiagnostics.warnAt(element, "ktox-lua: $what")
    }

    override fun nativeCallValue(
        rendered: String,
        element: KtExpression,
        context: TranspilerContext,
    ): String {
        val property = element.parent as? KtProperty
        if (property != null && property.isLocal && property.initializer === element) return rendered
        if (isFullyParenthesized(rendered)) return rendered
        return "($rendered)"
    }

    private fun isFullyParenthesized(rendered: String): Boolean {
        if (!rendered.startsWith("(") || !rendered.endsWith(")")) return false
        var depth = 0
        for ((i, ch) in rendered.withIndex()) {
            when (ch) {
                '(' -> depth++
                ')' -> if (--depth == 0 && i != rendered.lastIndex) return false
            }
        }
        return depth == 0
    }

    /** A native calls a function: the object's method, bound to it (`ktox_sam_fn`, ktox-lib.lua). */
    override fun samHandoff(
        value: String,
        handoff: com.isycat.ktox.core.SamHandoff,
        element: KtExpression,
        context: TranspilerContext,
    ): String = "ktox_sam_fn($value, \"${handoff.method}\")"

    /**
     * Transpiles an annotated expression.
     * Example: `@Suppress("UNCHECKED_CAST") x` -> `x`
     */
    override fun transpileAnnotated(
        e: KtAnnotatedExpression,
        context: TranspilerContext,
    ): String = transpileExpression(e.baseExpression, context)

    /**
     * Transpiles a labeled expression.
     * Example: `loop@ for (i in 1..10)` -> `for i = 1, 10 do ... end`
     */
    override fun transpileLabeled(
        e: KtLabeledExpression,
        context: TranspilerContext,
    ): String = transpileExpression(e.baseExpression, context)

    /**
     * Transpiles a literal constant expression.
     *
     * Most literals are emitted verbatim.  Two Kotlin-specific formats are converted:
     * - **Binary literals** (`0b1010`) – not supported by Lua; converted to decimal.
     * - **Long suffix** (`42L`) – Lua's number type is always 64-bit; the `L` is stripped.
     * - **`null`** – mapped to Lua `nil`.
     * - **`true` / `false`** – passed through as-is (Lua uses the same keywords).
     *
     * Examples: `42` -> `42`, `null` -> `nil`, `0b1010` -> `10`, `42L` -> `42`
     */
    override fun transpileConstant(
        constantExpression: KtConstantExpression,
        context: TranspilerContext,
    ): String {
        // Digit SEPARATORS are a Kotlin source convenience carrying no value, and Lua has no
        // syntax for them at all — `1_000_000` is a parse error that takes the whole file with
        // it, so a perfectly ordinary readable constant broke everything downstream of it.
        // Numeric literals only: a Char constant may legitimately BE an underscore.
        val elementType = constantExpression.node.elementType
        val text =
            if (elementType == KtNodeTypes.INTEGER_CONSTANT || elementType == KtNodeTypes.FLOAT_CONSTANT) {
                constantExpression.text.replace("_", "")
            } else {
                constantExpression.text
            }
        return when {
            text == "null" -> {
                "nil"
            }

            // A Float LITERAL is a different number from the decimal that spells it: `0.1f` is
            // 0.100000001490116119384765625, and lua's own `0.1` is a nearer double. Core named the value.
            constantExpression.getUserData(com.isycat.ktox.core.KtoxLoweringPass.FLOAT_LITERAL_VALUE) != null ->
                checkNotNull(constantExpression.getUserData(com.isycat.ktox.core.KtoxLoweringPass.FLOAT_LITERAL_VALUE))

            // A Char is a one-character STRING here, and lua 5.1 has no `\u` escape: a character core decoded
            // ([KotlinMetadata.charLiteralCode]) is written as a decimal escape when it is not plain ASCII, which
            // covers the NUL a new CharArray is full of.
            elementType == KtNodeTypes.CHARACTER_CONSTANT -> luaCharLiteral(text)

            // Binary integer literal (Kotlin: 0b1010 or 0B1010) — not valid Lua syntax.
            text.startsWith("0b", ignoreCase = true) -> {
                text.drop(2).toLongOrNull(2)?.toString() ?: text
            }

            // Unsigned integer suffixes (42u, 42U, 42uL, 42UL) — strip all; Lua has no unsigned.
            // Must come before the Long check so that `100uL` is fully stripped (not just the L).
            text.contains(Regex("[uU][lL]?$")) -> {
                text.replace(Regex("[uUlL]+$"), "")
            }

            // Long literal suffix (42L) — strip the L; Lua numbers are always double/int64.
            text.endsWith("L") || text.endsWith("l") -> {
                text.dropLast(1)
            }

            // Float/double suffix (1.0f, 1.0F) — strip the f; Lua uses plain numbers. A FLOAT literal's only: a hex
            // integer ends in F as often as not, and `0xFF` lost its last digit (`0xF`), silently.
            elementType == KtNodeTypes.FLOAT_CONSTANT && (text.endsWith("f") || text.endsWith("F")) -> {
                text.dropLast(1)
            }

            else -> {
                text
            }
        }
    }

    /**
     * A Kotlin Char literal as lua writes the character it names: a one-character STRING, with a decimal escape for
     * anything that is not plain printable ASCII — lua 5.1 has no `\u` escape, so `'\u0000'` emitted verbatim was
     * the six characters of the escape rather than the NUL it names. Core reads the literal
     * ([com.isycat.ktox.core.KotlinMetadata.charLiteralCode]); this writes it.
     */
    internal fun luaCharLiteral(text: String): String {
        val code = com.isycat.ktox.core.KotlinMetadata.charLiteralCode(text) ?: return text
        return when {
            code in 32..126 && code != 34 && code != 92 -> "\"${code.toChar()}\""
            else -> "\"\\$code\""
        }
    }

    /**
     * Transpiles a string template expression.
     * Example: `"Hello, $name!"` -> `"Hello, " .. tostring(name) .. "!"`
     */
    override fun transpileStringTemplate(
        stringTemplate: KtStringTemplateExpression,
        context: TranspilerContext,
    ): String {
        if (stringTemplate.entries.isEmpty()) return "\"\""
        // If there are only literal entries, emit a quoted string directly.
        if (stringTemplate.entries.all { it is KtLiteralStringTemplateEntry }) {
            val raw = stringTemplate.entries.joinToString("") { it.text }
            return "\"${raw.escapeLua()}\""
        }
        // Otherwise build a concatenation, filtering out empty literal parts.
        val parts =
            stringTemplate.entries.mapNotNull { entry ->
                when (entry) {
                    is KtLiteralStringTemplateEntry -> {
                        val escaped = entry.text.escapeLua()
                        if (escaped.isEmpty()) null else "\"$escaped\""
                    }

                    is KtEscapeStringTemplateEntry -> {
                        "\"${entry.unescapedValue.escapeLua()}\""
                    }

                    is KtSimpleNameStringTemplateEntry -> {
                        // Transpile the interpolated reference (not its raw text) so object-member
                        // qualification, @NativeName, etc. apply — `$NAME` inside an object must
                        // become `tostring(Object.NAME)`, not the nil global `tostring(NAME)`.
                        // A String operand needs no tostring — Lua `..` concatenates strings directly.
                        val expr = entry.expression
                        val inner = if (expr != null) transpileExpression(expr, context) else "nil"
                        if (expr != null && producesString(expr, nonNullOnly = true)) {
                            luaConcatOperand(inner)
                        } else {
                            stringOf(expr, inner)
                        }
                    }

                    is KtBlockStringTemplateEntry -> {
                        val inner = transpileExpression(entry.expression, context)
                        if (producesString(entry.expression, nonNullOnly = true)) {
                            luaConcatOperand(inner)
                        } else {
                            stringOf(entry.expression, inner)
                        }
                    }

                    else -> {
                        "\"${entry.text.escapeLua()}\""
                    }
                }
            }
        return if (parts.isEmpty()) "\"\"" else parts.joinToString(" .. ")
    }

    /**
     * Qualifies a bare member property assignment on the implicit `self` receiver.
     * Called by the binary-expression transpiler when the core utility detects that the
     * left side of `=` is a non-local class member property (e.g. in an init block).
     */
    override fun transpileMemberPropertyAssignment(
        nativePropName: String,
        rhs: String,
        context: TranspilerContext,
    ): String = "${luaDot(implicitReceiver, nativePropName)} = $rhs"

    /**
     * Language-specific fallback for dot-qualified expressions.
     * Core handles @NativeName getter reads before calling this.
     * Example: `obj.method()` -> `obj:method()`
     */
    override fun transpileDotFallback(
        e: KtDotQualifiedExpression,
        context: TranspilerContext,
    ): String {
        // Remap stdlib receiver names (e.g. Random → ktox_random).
        val rawReceiver = (e.receiverExpression as? KtNameReferenceExpression)?.getReferencedName()
        val receiver =
            if (rawReceiver != null) {
                stdlibReceiverMappings[rawReceiver]
                    ?: transpileExpression(e.receiverExpression, context)
            } else {
                transpileExpression(e.receiverExpression, context)
            }
        val selector = e.selectorExpression ?: return receiver
        return when (selector) {
            is KtCallExpression -> {
                val funcName =
                    (selector.calleeExpression as? KtNameReferenceExpression)
                        ?.getReferencedName() ?: return "$receiver.${transpileExpression(selector, context)}"

                // Core resolved the OVERLOAD and found no rendering for it. This has to fire BEFORE
                // the name-keyed lowerings, not in the fall-through guard: `replace`/`replaceFirst`/
                // `split` all HAVE a lowering for their plain-String overload, so the Regex overload
                // reached a helper that treats the pattern as a lua PATTERN — plausible answers for
                // the syntax the two languages happen to share, wrong for the rest (#235).
                selector.stringSurfaceRejection()?.let { throw KtoxUnsupportedException(it) }

                // The lua target's Regex IS a lua pattern string, so `x.toRegex()` is `x` — the
                // conversion has no runtime object to build. Emitted as a colon call it was
                // `("a.c"):toRegex()`: a nil method, and before the receiver was parenthesised a chunk
                // that did not even load (#235).
                //
                // Lua patterns are NOT regex (`%` escapes, no alternation, `\d` is a literal d), so an
                // answer here agrees with Kotlin only for the syntax the two share. That is the lua
                // target's standing Regex divergence — reported, not introduced by this fix.
                // `toRegex()` builds the runtime's Regex (core's REGEX_VALUE carries the options as flags).
                if (selector.engineMember() == "toRegex") return "ktox_Regex($receiver${luaRegexFlags(selector)})"

                // A Char member: core typed the receiver, which is the one fact this emitter cannot
                // work out for itself — a Char is a one-character lua string with no methods at all.
                selector.charMember()?.let { member ->
                    return charMemberCall(member, receiver, selector, context)
                }

                // A collection op on a STRING receiver is the CHAR-SEQUENCE overload: the characters
                // are the elements, so the receiver is exploded and the answer is put back into the
                // shape Kotlin's own overload has. Both halves are core's decision (#235); this
                // renders them. Without it every helper ran over a lua STRING — `#s` is its length but
                // `s[i]` is nil, so `ktox_take` answered a table of nothing and `ktox_first` nil.
                selector.stringElementOp()?.let { op ->
                    return renderStringElementOp(op, receiver, selector, context)
                }

                // Two shared names whose STRING meaning is a different helper entirely: `plus` is
                // CONCATENATION (routed to the list-append helper it answered a two-element table that
                // printed as `table: 0x…`) and `get` is a character read (it reached no helper at all
                // and emitted `("abc"):get(1)`).
                if (selector.hasCharSequenceReceiver()) {
                    STRING_RECEIVER_HELPERS[funcName]?.let { helper ->
                        return ktoxCall(helper, receiver, transpileArgs(selector, context))
                    }
                }

                // The numeric coercion family (coerceAtMost/coerceAtLeast/coerceIn) → the math lib:
                // x.coerceAtMost(hi) → ktox_math.min(x, hi), coerceAtLeast → max, coerceIn(lo, hi) →
                // ktox_math.clamp(x, lo, hi).
                //
                // On CORE's decision, not this file's: which overload the call site means and what its
                // bounds are is settled once in the lowering and stamped, so the SAFE-call paths lower
                // it too. Reading the NAME here was the whole of #238 — only this path had the branch,
                // and `x?.coerceAtLeast(1)` emitted a colon call on a number.
                selector.getUserData(KtoxLoweringPass.COERCE_LOWERING)?.let { mathOp ->
                    return "ktox_math.$mathOp($receiver, ${transpileArgs(selector, context)})"
                }

                // The FINAL callee name (native or source), already resolved by CORE against the
                // receiver's type and passed in — the language never resolves, never substitutes.
                val nativeName = funcName

                // A call whose resolved @NativeName is a Lua metamethod (e.g. `__add`, `__eq`,
                // `__len`) must render as the operator — a metamethod is only reachable via its
                // operator, never as a `:__add()` call.  Parenthesize to preserve precedence.
                METAMETHOD_BINARY_OPERATORS[nativeName]?.let { op ->
                    return "($receiver $op ${transpileArgs(selector, context)})"
                }
                METAMETHOD_UNARY_OPERATORS[nativeName]?.let { op ->
                    return "($op$receiver)"
                }

                // Kotlin Pair constructor: a.to(b) → {a, b}. The standard library's own `to`, by the
                // frontend's binding — a program member named `to` is the member (`e:to(3)`), which
                // keyed on the name alone this would build a table of.
                if (nativeName == "to" && selector.boundToStandardLibrary()) {
                    val args = transpileArgs(selector, context)
                    return "ktox_pairOf($receiver, $args)"
                }
                // obj.apply { ... } → ktox_apply(obj, function(self) body end)
                if (selector.isScopeFunctionCall("apply")) {
                    val lambda =
                        selector.lambdaArguments.firstOrNull()?.getLambdaExpression()
                            ?: selector.valueArguments
                                .firstOrNull()
                                ?.getArgumentExpression() as? KtLambdaExpression
                    if (lambda != null) {
                        val outerIndent = writer.indentOf(writer.currentIndent)
                        writer.indent()
                        val body = transpileBody(lambda.bodyExpression, context)
                        writer.dedent()
                        return "ktox_apply($receiver, function(${rebindingAliasInside(lambda)})\n$body\n${outerIndent}end)"
                    }
                    // A function VALUE where the lambda would stand (`sb.apply(block)`, core's FUNCTION_TYPED_ARGUMENT):
                    // the runtime calls it with the receiver and answers the receiver. It rendered as a member call.
                    selector.valueArguments.firstOrNull()?.getArgumentExpression()?.let { fn ->
                        return "ktox_apply($receiver, ${transpileExpression(fn, context)})"
                    }
                }
                // obj.run { ... } → (function(self) body end)(obj)
                if (selector.isScopeFunctionCall("run")) {
                    val lambda =
                        selector.lambdaArguments.firstOrNull()?.getLambdaExpression()
                            ?: selector.valueArguments
                                .firstOrNull()
                                ?.getArgumentExpression() as? KtLambdaExpression
                    if (lambda != null) {
                        val outerIndent = writer.indentOf(writer.currentIndent)
                        writer.indent()
                        val body = transpileBody(lambda.bodyExpression, context)
                        writer.dedent()
                        return "(function(${rebindingAliasInside(lambda)})\n$body\n${outerIndent}end)($receiver)"
                    }
                }
                // The Regex overloads, over lua patterns. Each is a DIFFERENT helper because the
                // pattern-based answer differs from the plain-string one: `replaceFirst(Regex, …)`
                // shared `ktox_replaceRegex` with `replace` and so replaced EVERY match — a silently
                // wrong answer, not a crash; `split(Regex)` reached the plain-delimiter helper and so
                // never split at all; and `contains(Regex)` reached a plain `find`, which is only right
                // when the pattern happens to be literal text (#235).
                if (selector.engineMember() != null || (selector.isStdlibEligibleCall() && selector.isFirstArgRegex)) {
                    REGEX_HELPERS[funcName]?.let { helper ->
                        val args = transpileArgs(selector, context)
                        // `regex.matches(s)` is the same test as `s.matches(regex)` with the operands
                        // the other way round, and the pattern search takes the INPUT first: rendering
                        // the receiver as the input searched `"abc"` inside the pattern and answered
                        // false for a match (#235).
                        return if (selector.hasRegexReceiver()) {
                            ktoxCall(helper, args, receiver)
                        } else {
                            ktoxCall(helper, receiver, args)
                        }
                    }
                }
                // receiver.toString() → tostring(receiver): uses __tostring metamethod if defined, safe for all types;
                // `n.toString(radix)` is the number in that base, through the runtime (`(255):toString(16)` indexed a number).
                if (funcName == "toString" && selector.valueArguments.size <= 1 &&
                    selector.isStdlibEligibleCall()
                ) {
                    if (selector.valueArguments.size == 1) {
                        return ktoxCall("intToString", receiver, transpileArgs(selector, context))
                    }
                    return stringOf(e.receiverExpression, receiver)
                }
                // Tuple/Map.Entry `componentN()` → the same index read `first`/`second`/`third` get.
                // Positional destructuring was already lowered; the EXPLICIT call form — what an
                // author writes mid-chain, where destructuring is not available — landed as a colon
                // call on a plain table. A DATA CLASS componentN is a different thing entirely (the
                // Nth declared property), which is why this is gated on the receiver's type.
                tupleComponentIndex(funcName, selector, e.receiverExpression)?.let { index ->
                    return "$receiver[$index]"
                }
                // A Grouping operation core classified: before the collection helpers, which share its names.
                selector.getUserData(com.isycat.ktox.core.KtoxGrouping.GROUPING_OP)?.let { op ->
                    return groupingCall(op, receiver, selector, transpileArgs(selector, context))
                }
                integralToInt(selector, receiver)?.let { return it }
                // A COMPARATOR's member (core's COMPARATOR_VALUE on the receiver): the comparator table's own method,
                // never the same-named list helper - `compareBy { }.reversed()` reversed a LIST.
                if (funcName in KotlinMetadata.COMPARATOR_MEMBERS &&
                    e.receiverExpression.getUserData(KtoxLoweringPass.COMPARATOR_VALUE) == true
                ) {
                    return "$receiver:$funcName(${transpileArgs(selector, context)})"
                }
                if (isKtoxLibFunction(funcName) &&
                    selector.isStdlibEligibleCall() &&
                    // A stdlib MODULE receiver shares names with the collection mutators —
                    // `Random.shuffle(xs)` is `ktox_random.shuffle(xs)`, not `ktox_shuffle(Random, xs)`.
                    // routesToCollectionHelper answers "helper" for an unresolvable receiver, and a
                    // module name resolves to no TYPE, so the module check has to be made here.
                    !isStdlibModuleReceiver(rawReceiver, receiver) &&
                    routesToCollectionHelper(e.receiverExpression, funcName, selector)
                ) {
                    // ONE decision point for the map-vs-list shape — see [helperRouteFor].
                    val (effectiveName, effectiveReceiver) =
                        helperRouteFor(e, selector, funcName, receiver, context)
                    return wrappedIntSum(
                        selector,
                        ktoxCall(effectiveName, effectiveReceiver, helperArgs(selector, effectiveName, context)),
                    )
                }
                extensionSelectorName(e, selector)?.let { extName ->
                    return freeExtensionCall(extName, receiver, transpileArgs(selector, context))
                }
                val args = transpileArgs(selector, context)
                // Static receivers (singletons / companion objects) use dot syntax.
                // Also use dot syntax when the receiver is a stdlib module (e.g.
                // ktox_random, ktox_time.Duration) — detected by a ktox_ prefix
                // or by the raw receiver name being in stdlibReceiverMappings.
                val isStdlibReceiver = isStdlibModuleReceiver(rawReceiver, receiver)
                // A receiver whose TYPE is an object singleton dispatches dot however it is spelled —
                // `self` inside an extension on that object included, which is where the colon form
                // handed the object itself to the member's first parameter.
                val receiverIsStaticObject = receiverTypeIsStaticObject(e.receiverExpression)
                // A member the frontend bound to a companion or an object (core's RESOLVED_CALLEE): a library's
                // (`Uuid.parse(text)`) as much as the program's, which the names above know alone. Not the host's,
                // whose objects' members are its methods.
                val calleeIsStatic = selector.getUserData(KtoxLoweringPass.RESOLVED_CALLEE)?.staticOwner?.let { !it.instanceLike && !it.hostMade } == true
                if (selector.getUserData(KtoxLoweringPass.RECEIVER_FUNCTION_VALUE_CALL) == true) {
                    // `value.fn(args)` on a function VALUE typed `T.() -> R`: the qualifier is the
                    // function's first argument — the colon form was a nil METHOD on the value.
                    freeExtensionCall(nativeName, receiver, args)
                } else if (e.getUserData(KtoxLoweringPass.FREE_FUNCTION_CALL) == true) {
                    // A FREE getter (extension property on a native-class receiver, #86): the
                    // receiver is the ARGUMENT — the class table the colon form would dispatch
                    // through may never exist as a global in the running VM.
                    if (args.isEmpty()) "$nativeName($receiver)" else "$nativeName($receiver, $args)"
                } else if (selector.getUserData(KtoxLoweringPass.OPERATOR_INVOKE_CALL) == true) {
                    operatorInvokeOn(luaDot(receiver, nativeName), selector, args)
                } else if (receiver in staticReceivers || receiverIsStaticObject || isStdlibReceiver || calleeIsStatic) {
                    "${luaDot(receiver, nativeName)}($args)"
                } else if (selector.getUserData(KtoxLoweringPass.FUNCTION_PROPERTY_CALL) == true) {
                    // A function-typed PROPERTY invocation: the colon form would inject the
                    // receiver as the stored lambda's first argument (KTOX-ISSUES #11).
                    "${luaDot(receiver, nativeName)}($args)"
                } else if (selector.getUserData(KtoxLoweringPass.FUNCTION_VALUE_INVOKE) == true) {
                    // Explicit `.invoke()` on a FUNCTION VALUE — the receiver IS the callable (#153).
                    "$receiver($args)"
                } else if (nativeName in fileTranspiler?.extensionFreeFaceNames.orEmpty()) {
                    // A FREE FACE can never be dispatched through the receiver: the name lives in
                    // the module, not on the handle, so the colon form indexes a field nothing put
                    // there and dies on the first call. Reached when something renamed the callee
                    // onto a free face without the free-call tag surviving to here — one guard
                    // beats trusting every path that could rename it.
                    freeExtensionCall(nativeName, receiver, args)
                } else if (selector.getUserData(KtoxLoweringPass.RUNTIME_CLASS_STATIC) != null) {
                    // A runtime class's companion static (`Result.success(x)`): the runtime table's own function.
                    "ktox_${selector.getUserData(KtoxLoweringPass.RUNTIME_CLASS_STATIC)}.$nativeName($args)"
                } else {
                    // The colon call is the ONLY shape that lands a bare name on a plain table, so
                    // the rejection belongs here and not before the dot-syntax branches above —
                    // `Random.shuffle(xs)` is a stdlib MODULE call that shares a mutator's name.
                    rejectUnloweredCollectionMember(selector, funcName)
                    rejectUnloweredStandardLibraryCall(selector, funcName)
                    luaMethodCall(luaPrefixExpression(receiver), nativeName, args)
                }
            }

            is KtNameReferenceExpression -> renderPropertyRead(e, selector, receiver)

            else -> {
                "$receiver.${transpileExpression(selector, context)}"
            }
        }
    }

    /**
     * Renders a plain property READ `receiver.prop` — the stdlib lowerings, the enum sidecars and
     * the extension-property faces — with [receiver] already rendered.
     *
     * SHARED by the plain-dot fallback, the safe-call flat fallback and the temp-chain step
     * renderer: an extension property reached through `?.` must resolve to the SAME free/method
     * face a direct read does. The safe paths used to emit a RAW FIELD read (`__t0.asPocketUnit`),
     * silently nil at runtime while the direct read called the free getter (#173).
     *
     * NOTE: enum constants, value-class identity, @NativeName accessors/renames and custom getter
     * bodies never reach here — CORE resolves them (transpileResolvedMemberRead) and pushes the
     * result through the emit hooks. Only Lua-specific stdlib lowerings and the plain field default
     * remain — gated on core's STDLIB_ELIGIBLE classification (a user member claiming a stdlib-ish
     * name must stay a plain member access). The extension-property maps are RESOLVED-backed
     * (populated from user source), so they are not gated.
     */
    private fun renderPropertyRead(
        e: KtQualifiedExpression,
        selector: KtNameReferenceExpression,
        receiver: String,
    ): String {
        val propName = selector.getReferencedName()
        // A library's extension property on a built-in receiver: the free getter the library emitted for it.
        e.getUserData(KtoxLoweringPass.CLASSPATH_EXTENSION_PROPERTY)?.let { property ->
            LuaFileTranspiler.luaExtensionPrefix(property.receiverBase)?.let { return "${it}_${property.name}($receiver)" }
        }
        val stdlibEligible = e.isStdlibEligibleMember()
        // A Char has no runtime identity in lua — it is a one-character string — so `c.code` emitted
        // `c.code` (nil) and, on a Char LITERAL, `'a'.code`, which does not even LOAD. Core typed the
        // receiver; the parenthesising is [luaMemberRef]'s job and the VALUE is this one's (#235).
        e.stringSurfaceRejection()?.let { throw KtoxUnsupportedException(it) }
        e.charMember()?.let { member ->
            return ktoxCall(CHAR_MEMBER_HELPERS[member] ?: member, receiver, "")
        }
        // A kotlin.math extension property (core's MATH_EXTENSION on the read): the runtime's function of the number.
        e.getUserData(KtoxLoweringPass.MATH_EXTENSION)?.let { property ->
            return "ktox_math.${if (property == "absoluteValue") "abs" else property}($receiver)"
        }
        return when {
            // A range's `first` / `last` / `step` (core's RANGE_BOUND_READ): the bounds the runtime marked the
            // range's table with. `step` read a field the table has not got (nil), and `last` read the table's
            // final element, which an empty range has not got either where Kotlin still answers `(1..0).last`.
            e.getUserData(KtoxLoweringPass.RANGE_BOUND_READ) == true -> {
                "${RANGE_BOUND_HELPERS.getValue(propName)}($receiver)"
            }

            // A range is materialized as a table, so its `last` is that table's final element. The raw
            // field read answered nil, which then flowed into arithmetic (#235).
            stdlibEligible && propName == "last" -> "ktox_last($receiver)"

            // A MAP's `size` is its ENTRY COUNT, and a map lives in a table's HASH part — `#(m)` is
            // 0 there, so `m.size` answered a plain wrong NUMBER with no error anywhere. It was
            // right only by accident when the keys happened to be 1..n, and `m.keys.size` (the same
            // question, spelled through the view) was always correct, which is what hid it.
            stdlibEligible && propName == "size" && e.receiverExpression.resolvesToMapType() -> {
                "ktox_mapSize($receiver)"
            }

            stdlibEligible && propName in KotlinMetadata.LENGTH_PROPERTIES -> {
                "#($receiver)"
            }

            // `List.lastIndex` and `List.indices` had NO branch here, so both fell to the plain field
            // default: `xs.lastIndex` read nil where Kotlin answers size - 1, and `xs.indices` read
            // nil so `#nil` blew up the moment anything asked its size. Only the `for (i in
            // xs.indices)` FORM was lowered (to a numeric for, which is strictly better and stays),
            // so every OTHER position was silently nil. The receiver appears ONCE in each.
            stdlibEligible && propName == "lastIndex" -> {
                "(#($receiver) - 1)"
            }

            stdlibEligible && propName == "indices" -> {
                "ktox_indices($receiver)"
            }

            // `KClass.simpleName` → the transpiler-injected class-name field, so a function body
            // can turn a class parameter into its registered name (e.g. a library overload
            // `fun BaseNPC.addNewModifier(..., modifier: KClass<…>, …) = addNewModifier(…,
            // modifier.simpleName, …)`). The field is written by class transpilers that opt in
            // (e.g. engine-bound classes via their class transpiler).
            stdlibEligible && propName == "simpleName" && isKClassReceiver(e.receiverExpression) -> {
                "$receiver.__ktox_class_name"
            }

            stdlibEligible && propName in KTOX_TABLE_PROPERTIES -> {
                "ktox_$propName($receiver)"
            }

            // Kotlin Pair.first / Pair.second → Lua numeric index [1] / [2]
            stdlibEligible && KotlinMetadata.PAIR_INDEX_PROPERTIES[propName] != null -> {
                "$receiver[${KotlinMetadata.PAIR_INDEX_PROPERTIES[propName]}]"
            }

            // Enum `.ordinal`: entry values are their wire STRINGS at runtime, so
            // the declaration index lives in the enum's __ktox_ordinal sidecar.
            propName == "ordinal" && enumClassOfRead(e, e.receiverExpression) != null -> {
                "${enumClassOfRead(e, e.receiverExpression)}.__ktox_ordinal[$receiver]"
            }

            // Enum `.name` (the KOTLIN entry name, "DIAMOND"): same sidecar treatment as ordinal —
            // it is not the wire value and not derivable from it (#225).
            propName == "name" && enumClassOfRead(e, e.receiverExpression) != null -> {
                "${enumClassOfRead(e, e.receiverExpression)}.__ktox_name[$receiver]"
            }

            // Enum CONSTRUCTOR-property reads (`stat.wire`): the entry IS a raw wire
            // string at runtime, so declared ctor vals live in per-property sidecars
            // exactly like ordinal (#131: `it.wire` in fromWire read nil off a string
            // and the find never matched). Core's answer first ([KtoxLoweringPass.ENUM_PROPERTY_READ], stamped on
            // the READ, a safe one included): `a?.symbol` on a `Suit?` read a field off the wire string.
            e.getUserData(com.isycat.ktox.core.KtoxLoweringPass.ENUM_PROPERTY_READ) != null -> {
                "${e.getUserData(com.isycat.ktox.core.KtoxLoweringPass.ENUM_PROPERTY_READ)}.__ktox_prop_$propName[$receiver]"
            }

            resolvedEnumClassOf(e.receiverExpression) != null &&
                enumDeclaresCtorProperty(resolvedEnumClassOf(e.receiverExpression)!!, propName) -> {
                "${resolvedEnumClassOf(e.receiverExpression)}.__ktox_prop_$propName[$receiver]"
            }

            // Primitive extension property: receiver.propName → luaName(receiver).
            // A receiver whose own type declares the name keeps MEMBER access (#95).
            extensionProperties[propName] != null &&
                !receiverMemberShadowsExtension(e.receiverExpression, propName, compiledProperty = true) &&
                !untypedReceiverClaimedElsewhere(e.receiverExpression, propName) -> {
                "${extensionProperties[propName]}($receiver)"
            }

            // Class extension property: receiver.kotlinName → receiver:luaName()
            classExtensionProperties[propName] != null &&
                !receiverMemberShadowsExtension(e.receiverExpression, propName, compiledProperty = true) &&
                !untypedReceiverClaimedElsewhere(e.receiverExpression, propName) -> {
                "$receiver:${classExtensionProperties[propName]}()"
            }

            else -> {
                // Same name visible as an extension property on several receiver types →
                // pick by the receiver's inferred type (KTOX-ISSUES #16).
                val ambiguous =
                    fileTranspiler?.ambiguousExtensionProperties?.get(propName)?.let { candidates ->
                        resolveAmbiguousExtension(propName, candidates, e.receiverExpression, selector)
                    }
                when {
                    ambiguous == null -> luaMemberRef(receiver, propName)
                    ambiguous.isFreeFace -> "${ambiguous.emittedName}($receiver)"
                    else -> "$receiver:${ambiguous.emittedName}()"
                }
            }
        }
    }

    /** [renderPropertyRead] for the temp-chain step renderer, which lives outside this class. */
    internal fun renderChainPropertyRead(
        qualified: KtQualifiedExpression,
        selector: KtNameReferenceExpression,
        receiver: String,
    ): String = renderPropertyRead(qualified, selector, receiver)

    /**
     * The emitted FREE-function name a selector CALL routes to when its callee is an EXTENSION, or
     * null when it is not extension-routed and the caller's own member/static/stdlib rendering
     * applies.
     *
     * SHARED by the plain-dot fallback, the flat safe fallback and the temp-chain step renderer —
     * the call-side twin of [renderPropertyRead], and for the same reason (#173/#184). Routing is a
     * property of the SOURCE receiver's TYPE, so it is decided from [qualified]'s receiver
     * expression; the RENDERED receiver never participates, because inside a temp chain it is an
     * untypeable `__tN`. The temp-chain renderer used to re-implement call rendering with no routing
     * at all, so an extension FUNCTION reached through `?.` emitted `__t0:findModifier(x)` — a nil
     * METHOD at runtime — while the 17 direct call sites in the same build emitted the free face.
     *
     * Only the NAME is shared: each caller renders the arguments itself, exactly once, because
     * argument transpilation emits lambda bodies and carries the collection-routing stamps.
     *
     * Both maps are RESOLVED-backed (populated from user/library source extension declarations plus
     * kotlin.math's int extensions), not name guesses, so neither is STDLIB_ELIGIBLE-gated. A
     * receiver whose own type declares the name keeps MEMBER dispatch (#95/#163/#167); a
     * KClass-overload pair (a lib extension sharing a native member's name) routes ONLY on a
     * `::class` argument (#100/#126); a name visible on several receiver types picks by the
     * receiver's inferred type (#16).
     */
    internal fun extensionSelectorName(
        qualified: KtQualifiedExpression,
        selector: KtCallExpression,
    ): String? {
        val funcName =
            (selector.calleeExpression as? KtNameReferenceExpression)?.getReferencedName() ?: return null
        // The frontend already picked (#210's lua half): a MEMBER call never routes to a same-named
        // extension's free face, whatever the receiver's spelling can or cannot say about its type.
        if (selector.getUserData(KtoxLoweringPass.RESOLVED_CALLEE)?.isExtension == false) return null
        // A function type's own `invoke` (`h.cb.invoke(6)`) calls the value, whatever extension the program names so.
        if (selector.getUserData(KtoxLoweringPass.FUNCTION_VALUE_INVOKE) == true) return null
        // A member's accessor a property read was rewritten to is that member's, whatever extension is spelled like it.
        if (selector.getUserData(KtoxLoweringPass.MEMBER_ACCESSOR_CALL) == true) return null
        // A CLASSPATH extension the frontend bound is its descriptor's free face — the receiver
        // prefix the library emitted under, the name, the overload suffix — whatever the by-name
        // maps below hold for the name. Those maps admit what the loader's scan lists, not what
        // the frontend bound; a marker-free library's call left to them dispatches a method the
        // receiver never carried (`wisp:says(...)`), a nil method.
        classpathExtensionFace(selector)?.let { return it }
        primitiveExtensionFunctions[funcName]?.let { extLuaName ->
            if (!receiverMemberShadowsExtension(qualified.receiverExpression, funcName) &&
                classLiteralGatePasses(funcName, selector)
            ) {
                // The prefix is this language's; WHICH overload the arguments chose is core's, and
                // it stamped the suffix that keeps them apart.
                return extLuaName + selector.getUserData(KtoxLoweringPass.CALL_EXTENSION_OVERLOAD_SUFFIX).orEmpty()
            }
        }
        val candidates = fileTranspiler?.ambiguousExtensionFunctions?.get(funcName) ?: return null
        // The receiver's candidate names the set; WHICH overload of it the arguments chose is
        // core's stamp, appended here as on the unambiguous path above — a classpath overload
        // set beside an unrelated same-named extension reached the unsuffixed name without it.
        val suffix = selector.getUserData(KtoxLoweringPass.CALL_EXTENSION_OVERLOAD_SUFFIX).orEmpty()
        return resolveAmbiguousExtension(funcName, candidates, qualified.receiverExpression, selector)
            ?.let { it.emittedName + suffix }
    }

    /** The emitted call shape of an extension's free face: the receiver is its FIRST ARGUMENT. */
    internal fun freeExtensionCall(
        name: String,
        receiver: String,
        args: String,
    ): String = if (args.isEmpty()) "$name($receiver)" else "$name($receiver, $args)"

    /**
     * The lua free face of a CLASSPATH extension the frontend bound [site] to
     * ([boundClasspathExtension]), composed as the library's declaration emitter composed it:
     * this language's own prefix for a built-in receiver (`string_`), the receiver class's prefix
     * else, then the Kotlin name and the overload suffix. Null when the call is not one, or when
     * the receiver names no prefix.
     */
    internal fun classpathExtensionFace(site: KtElement): String? {
        val emission = site.boundClasspathExtension() ?: return null
        val prefix = LuaFileTranspiler.luaExtensionPrefix(emission.receiverBase) ?: emission.receiverPrefix ?: return null
        return prefix + "_" + emission.name + emission.suffix
    }

    /**
     * The lua free face of an EXTENSION the frontend bound [site] to, source or classpath: a
     * SOURCE declaration's is composed as its declaration emitter composes it
     * ([KtoxResolution.extensionFreeNameOf], this language's own prefix for a built-in receiver);
     * a CLASSPATH declaration's is [classpathExtensionFace]. Null for a call that is not an
     * extension's, or a `@NativeName` extension, which is the engine's member.
     */
    internal fun boundExtensionFreeFace(site: KtElement): String? {
        val callee = site.getUserData(KtoxLoweringPass.RESOLVED_CALLEE) ?: return null
        if (!callee.isExtension || callee.nativeName != null) return null
        val declaration = callee.declaration ?: return classpathExtensionFace(site)
        val resolution = fileTranspiler?.resolution ?: return null
        resolution
            .extensionFreeNameOf(declaration) { simple -> resolveSourceSymbol(simple) as? org.jetbrains.kotlin.psi.KtClassOrObject }
            ?.let { return it }
        val prefix = LuaFileTranspiler.luaExtensionPrefix(declaration.receiverTypeReference?.text ?: return null) ?: return null
        return prefix + "_" + declaration.name + resolution.extensionOverloadSuffix(declaration)
    }

    /**
     * Language-specific fallback for safe dot-qualified expressions.
     * Core handles @NativeName getter reads before calling this.
     * Example: `obj?.method()` -> `obj and obj:method()`
     */
    override fun transpileSafeDotFallback(
        e: KtSafeQualifiedExpression,
        context: TranspilerContext,
    ): String {
        // A COMPLEX receiver (anything but a plain name/`this`) makes the flat
        // `X ~= nil and … or nil` pattern unsound: X re-evaluates (a call runs twice — #149),
        // and a multi-step chain splices the whole and/or text in as the next step's
        // receiver, which is invalid Lua once a `:call()` lands on it (#157). Desugar
        // through the statement-path temp chain inside an IIFE instead. Single-step
        // chains on simple names keep the flat form (and the specialized branches below).
        val complexChain = e.extractNullSafeChain()
        if (complexChain != null &&
            e.receiverExpression !is KtNameReferenceExpression &&
            e.receiverExpression !is org.jetbrains.kotlin.psi.KtThisExpression
        ) {
            val innerWriter = writer.createInnerWriter()
            val inner = makeInner(innerWriter)
            val innerCtx = context.makeInner(innerWriter, inner)
            innerWriter.beginBlock("(function()")
            inner.emitNullSafeBlock(complexChain, innerCtx) { finalVar ->
                innerWriter.line("return $finalVar")
            }
            innerWriter.endBlock("end)()")
            return innerWriter.toString().trim()
        }

        // Flat fallback for safe access used in an expression context (e.g. inside
        // an already-emitted do-block or as a return value). The full desugaring
        // only triggers at statement level via transpileLocalProperty /
        // transpileStatement.
        val rawReceiver = (e.receiverExpression as? KtNameReferenceExpression)?.getReferencedName()
        val receiver =
            if (rawReceiver != null) {
                stdlibReceiverMappings[rawReceiver]
                    ?: transpileExpression(e.receiverExpression, context)
            } else {
                transpileExpression(e.receiverExpression, context)
            }
        val selector = e.selectorExpression ?: return receiver
        return when (selector) {
            is KtCallExpression -> {
                val funcName =
                    (selector.calleeExpression as? KtNameReferenceExpression)
                        ?.getReferencedName()
                        ?: return "$receiver and $receiver.${transpileExpression(selector, context)}"
                // The numeric coercion family, from the SAME core stamp the direct path reads — the
                // flat safe path had no branch at all, so `x?.coerceAtLeast(1)` rendered
                // `x and x:coerceAtLeast(1)`: indexing a number (#238).
                selector.getUserData(KtoxLoweringPass.COERCE_LOWERING)?.let { mathOp ->
                    val call = "ktox_math.$mathOp($receiver, ${transpileArgs(selector, context)})"
                    return "$receiver ~= nil and $call or nil"
                }
                // Kotlin Pair constructor: a?.to(b) → a ~= nil and {a, b} or nil — the standard
                // library's own `to`, by the frontend's binding, as on the plain-dot path.
                if (funcName == "to" && selector.boundToStandardLibrary()) {
                    val args = transpileArgs(selector, context)
                    return "$receiver ~= nil and ktox_pairOf($receiver, $args) or nil"
                }
                // obj?.apply { ... } → obj ~= nil and ktox_apply(obj, function(self) body end) or nil
                if (selector.isScopeFunctionCall("apply")) {
                    val lambda =
                        selector.lambdaArguments.firstOrNull()?.getLambdaExpression()
                            ?: selector.valueArguments
                                .firstOrNull()
                                ?.getArgumentExpression() as? KtLambdaExpression
                    if (lambda != null) {
                        val outerIndent = writer.indentOf(writer.currentIndent)
                        writer.indent()
                        val body = transpileBody(lambda.bodyExpression, context)
                        writer.dedent()
                        val call = "ktox_apply($receiver, function(${rebindingAliasInside(lambda)})\n$body\n${outerIndent}end)"
                        return safeValue(receiver, call, selector)
                    }
                }
                // obj?.run { ... } → obj ~= nil and (function(self) body end)(obj) or nil
                if (selector.isScopeFunctionCall("run")) {
                    val lambda =
                        selector.lambdaArguments.firstOrNull()?.getLambdaExpression()
                            ?: selector.valueArguments
                                .firstOrNull()
                                ?.getArgumentExpression() as? KtLambdaExpression
                    if (lambda != null) {
                        val outerIndent = writer.indentOf(writer.currentIndent)
                        writer.indent()
                        val body = transpileBody(lambda.bodyExpression, context)
                        writer.dedent()
                        val call = "(function(${rebindingAliasInside(lambda)})\n$body\n${outerIndent}end)($receiver)"
                        return safeValue(receiver, call, selector)
                    }
                }
                // A Grouping operation core classified, as on the plain-dot branch. Its answer is a map, never false.
                selector.getUserData(com.isycat.ktox.core.KtoxGrouping.GROUPING_OP)?.let { op ->
                    return "$receiver ~= nil and ${groupingCall(op, receiver, selector, transpileArgs(selector, context))} or nil"
                }
                integralToInt(selector, receiver)?.let { return safeValue(receiver, it, selector) }
                if (isKtoxLibFunction(funcName) &&
                    selector.isStdlibEligibleCall() &&
                    routesToCollectionHelper(e.receiverExpression, funcName, selector)
                ) {
                    // See the plain-dot branch: ONE decision point for the shape ([helperRouteFor]).
                    val (effectiveName, effectiveReceiver) =
                        helperRouteFor(e, selector, funcName, receiver, context)
                    val call =
                        wrappedIntSum(selector, ktoxCall(effectiveName, effectiveReceiver, helperArgs(selector, effectiveName, context)))
                    return safeValue(receiver, call, selector)
                }
                // receiver?.toString() → receiver ~= nil and <its Kotlin string> or nil. Lua's own `tostring` printed a
                // list as its table's address.
                if (funcName == "toString" && selector.valueArguments.size <= 1 &&
                    selector.isStdlibEligibleCall()
                ) {
                    if (selector.valueArguments.size == 1) {
                        return safeValue(receiver, ktoxCall("intToString", receiver, transpileArgs(selector, context)), selector)
                    }
                    return "$receiver ~= nil and ${stringOf(e.receiverExpression, receiver)} or nil"
                }
                extensionSelectorName(e, selector)?.let { extName ->
                    return safeValue(receiver, freeExtensionCall(extName, receiver, transpileArgs(selector, context)), selector)
                }
                val args = transpileArgs(selector, context)
                // Explicit `?.invoke()` on a FUNCTION VALUE (#153/#158): the receiver IS the
                // function — a `:invoke()` method call is a nil method at runtime.
                if (selector.getUserData(KtoxLoweringPass.FUNCTION_VALUE_INVOKE) == true) {
                    return safeValue(receiver, "$receiver($args)", selector)
                }
                // `value?.fn()` on a function VALUE with a receiver: the receiver is its argument.
                if (selector.getUserData(KtoxLoweringPass.RECEIVER_FUNCTION_VALUE_CALL) == true) {
                    return safeValue(receiver, freeExtensionCall(funcName, receiver, args), selector)
                }
                if (selector.getUserData(KtoxLoweringPass.OPERATOR_INVOKE_CALL) == true) {
                    return safeValue(receiver, operatorInvokeOn(luaDot(receiver, funcName), selector, args), selector)
                }
                // The FINAL callee name, already resolved by CORE and passed in.
                val nativeName = funcName
                // Static receivers (singletons / companion objects) use dot syntax.
                // Also use dot syntax for stdlib modules (ktox_ prefix or rawReceiver in mappings).
                val isStdlibReceiver = isStdlibModuleReceiver(rawReceiver, receiver)
                if (e.getUserData(KtoxLoweringPass.FREE_FUNCTION_CALL) == true) {
                    // A FREE getter (an extension property, whose receiver may carry no dispatch at
                    // all — #86 for a native class, #247 for the program's own): the receiver is
                    // the ARGUMENT.
                    safeValue(receiver, if (args.isEmpty()) "$nativeName($receiver)" else "$nativeName($receiver, $args)", selector)
                } else if (receiver in staticReceivers || isStdlibReceiver) {
                    safeValue(receiver, "$receiver.$nativeName($args)", selector)
                } else if (selector.getUserData(KtoxLoweringPass.RUNTIME_CLASS_STATIC) != null) {
                    // A runtime class's companion static (`Result.success(x)`): the runtime table's own function.
                    "ktox_${selector.getUserData(KtoxLoweringPass.RUNTIME_CLASS_STATIC)}.$nativeName($args)"
                } else {
                    rejectUnloweredStandardLibraryCall(selector, funcName)
                    "$receiver and ${luaMethodCall(receiver, nativeName, args)}"
                }
            }

            is KtNameReferenceExpression -> {
                // Identity, enum-constant, @NativeName accessor and rename cases never reach this fallback —
                // CORE resolves them (transpileResolvedMemberRead) and pushes through the emit hooks. The
                // rest goes through the SAME renderer the plain-dot fallback uses, so an extension
                // property keeps its free/method face behind a `?.` instead of degrading to a raw
                // field read (#173).
                "$receiver and ${renderPropertyRead(e, selector, receiver)}"
            }

            else -> {
                "$receiver and $receiver.${transpileExpression(selector, context)}"
            }
        }
    }

    /**
     * `receiver?.selector` as one lua expression, [value] being the selector applied to [receiver]. The compact
     * `receiver ~= nil and value or nil` turns a `false` value into nil, so a [selector] core found can answer false
     * goes through the false-preserving `ktox_safe_result` instead.
     */
    private fun safeValue(
        receiver: String,
        value: String,
        selector: KtExpression,
    ): String =
        if (selector.resultCanBeFalse()) {
            "ktox_safe_result($receiver, function() return $value end)"
        } else {
            "$receiver ~= nil and $value or nil"
        }

    /**
     * Renders a resolved member FIELD read (core has already resolved the target-language [name]).
     * For safe-qualified expressions (`?.`) emits the Lua nil-guard form.
     */
    override fun transpileQualifiedFieldRead(
        qualified: KtQualifiedExpression,
        name: String,
        context: TranspilerContext,
    ): String {
        val receiver = asExpression(qualified.receiverExpression, context)
        return if (qualified is KtSafeQualifiedExpression) {
            "$receiver and ${luaMemberRef(receiver, name)}"
        } else {
            luaMemberRef(receiver, name)
        }
    }

    /**
     * Renders a qualified property getter call for Lua.
     * Called by core when @NativeName resolves to a function-call getter (e.g. `GetFoo()`).
     * For safe-qualified expressions (`?.`) emits the Lua nil-guard form.
     */
    /**
     * Whether [receiver] is a stdlib MODULE (dot dispatch) rather than an ordinary value (colon).
     *
     * A `ktox_` prefix marks a module such as `ktox_random` or `ktox_time.Duration`. It must NOT
     * match a ktox HELPER CALL's result: `xs.first()` lowers to `ktox_first(xs)`, whose result is a
     * plain object needing colon dispatch. Without the paren check, `xs.first().team` emitted
     * `ktox_first(xs).GetTeam()` — the engine then reports "GetTeam called with 0 arguments" because
     * dot dispatch never passes self.
     */
    private fun isStdlibModuleReceiver(
        rawReceiver: String?,
        receiver: String,
    ): Boolean =
        (rawReceiver != null && stdlibReceiverMappings.containsKey(rawReceiver)) ||
            (receiver.startsWith("ktox_") && !receiver.contains("("))

    override fun transpileQualifiedPropertyRead(
        qualified: KtQualifiedExpression,
        access: PropertyAccessInfo,
        context: TranspilerContext,
    ): String {
        val rawReceiver = (qualified.receiverExpression as? KtNameReferenceExpression)?.getReferencedName()
        val receiver =
            if (rawReceiver != null) {
                stdlibReceiverMappings[rawReceiver] ?: asExpression(qualified.receiverExpression, context)
            } else {
                asExpression(qualified.receiverExpression, context)
            }
        // A FREE getter (extension on a native-class receiver, #86) takes the receiver as
        // its argument — the host class table the method form would need may not exist.
        if (access.isFreeFunction) {
            return if (qualified is KtSafeQualifiedExpression) {
                "$receiver and ${access.name}($receiver)"
            } else {
                "${access.name}($receiver)"
            }
        }
        return if (qualified is KtSafeQualifiedExpression) {
            "$receiver and $receiver:${access.name}()"
        } else {
            "$receiver:${access.name}()"
        }
    }

    /**
     * Protects stdlib-mapped function names (e.g. `IEEErem` from `kotlin.math`) from being
     * mis-classified as constructor calls by the heuristic fallback in [isConstructorCall].
     * Such names are registered in [stdlibCallMappings] and are definitively function calls.
     */
    override fun isKnownNonConstructorCall(callee: String?): Boolean =
        callee != null && stdlibCallMappings.containsKey(callee)

    /**
     * Transpiles a non-constructor function call expression.
     * Called by [KtExpressionTranspiler.transpileCall] when the binding context
     * (plus heuristic fallback) confirms the call is NOT a constructor call.
     *
     * Example: `add(a, b)` -> `add(a, b)`
     * Example: `min(a, b) -> ktox_math.min(a, b)`
     */
    override fun transpileFunctionCall(
        e: KtCallExpression,
        context: TranspilerContext,
    ): String {
        val calleeRef = e.calleeExpression as? KtNameReferenceExpression
        val calleeName = calleeRef?.getReferencedName()
        val callee = calleeName ?: transpileExpression(e.calleeExpression, context)
        val args = transpileArgs(e, context)

        // A dotted @NativeName target (`A.b`) cannot live in the tree as a name reference — core
        // stamps it and the emitter renders the qualified call directly (KTOX-ISSUES #35).
        e.getUserData(KtoxLoweringPass.DOTTED_NATIVE_CALLEE)?.let { dotted ->
            return if (args.isEmpty()) "$dotted()" else "$dotted($args)"
        }

        val chain = singleArgNullSafeChain(e)
        if (chain != null) {
            // The temp chain wraps the ARGUMENT; the CALL renders exactly as it does anywhere else,
            // with the chain's local (or its elvis default) standing in for the argument text.
            fun render(argText: String) =
                renderBareCall(e, calleeRef, calleeName, callee, argText, context, argIsSubstituted = true)

            val elvisDefault = chain.elvisDefault
            // A JUMP default (`foo(x?.y ?: return)`) has to stay STATEMENTS: wrapping it in an
            // IIFE would return from the wrapper instead of the enclosing function.
            val jumpDefault = elvisDefault != null && elvisDefault.isJumpExpression()
            if (!jumpDefault) {
                // Everything else becomes an IIFE that RETURNS the call's value. Emitting these
                // as statements and answering "" made the call worthless anywhere its value was
                // wanted — a `when` branch shaped like this answered nil, so every caller read it
                // as "nothing at all" (pocket2 KTOX-ISSUES #201).
                val innerWriter = writer.createInnerWriter()
                val inner = makeInner(innerWriter)
                val innerCtx = context.makeInner(innerWriter, inner)
                innerWriter.beginBlock("(function()")
                inner.emitNullSafeBlock(chain, innerCtx) { finalVar ->
                    if (elvisDefault != null) {
                        innerWriter.beginBlock("if $finalVar ~= nil then")
                        innerWriter.line("return ${render(finalVar)}")
                        innerWriter.dedent()
                        innerWriter.line("else")
                        innerWriter.indent()
                        val default = inner.transpileExpression(elvisDefault, innerCtx)
                        innerWriter.line("return ${render(default)}")
                        innerWriter.endBlock()
                    } else {
                        innerWriter.line("return ${render(finalVar)}")
                    }
                }
                innerWriter.endBlock("end)()")
                return innerWriter.toString().trim()
            }
            emitNullSafeBlock(chain, context) { finalVar ->
                writer.beginBlock("if $finalVar ~= nil then")
                writer.line(render(finalVar))
                writer.dedent()
                writer.line("else")
                writer.indent()
                transpile(elvisDefault!!, context)
                writer.endBlock()
            }
            return ""
        }

        return renderBareCall(e, calleeRef, calleeName, callee, args, context)
    }

    /**
     * Renders a BARE (unqualified) call from its callee and its already-rendered argument TEXT:
     * every stdlib lowering, then the implicit-receiver question, then the plain fallback.
     *
     * ONE renderer for EVERY path that emits such a call, which is the whole point. This used to be
     * the tail of [transpileFunctionCall], so the null-safe-chain branch — which returns some two
     * hundred lines earlier to build its temp chain — reached none of it and spliced the raw source
     * name: `listOfNotNull(__t1)`, `listOf(__t1)`, `setOf(__t1)`, nil globals in every VM, beside a
     * correct `ktox_listOfNotNull(a, b)` from the identical callee one argument to the left
     * (KTOX-ISSUES #212). #217 factored out only the callee's OWNER, which left the other half of
     * the same question — whether the stdlib renders this call as a call at all — still duplicated;
     * `listOf(x?.y)` is the table literal `{__t1}` and no name lookup can express that.
     *
     * [resolvedCallee] is the FINAL callee name for simple (unqualified) calls, already resolved by
     * CORE (overload-aware, e.g. addThing(5) → AddByCount) and passed in — never resolved here.
     * [calleeName] is null strictly when the callee is not a simple name (and [resolvedCallee] is
     * then the transpiled callee expression).
     *
     * [argIsSubstituted] says [args] is a rendering of the call's ONE value argument that the
     * argument PSI no longer describes — the temp-chain local, or its elvis default. The two
     * branches that re-read that PSI (a `*spread` list factory, a map factory's `k to v` pairs) must
     * take the text instead: re-transpiling would splice the safe call back in and evaluate every
     * step of the chain a second time. The scope-function forms need no such care — `with`/`run`
     * take a LAMBDA, which is never a null-safe chain, so they cannot be reached this way.
     */
    private fun renderBareCall(
        e: KtCallExpression,
        calleeRef: KtNameReferenceExpression?,
        calleeName: String?,
        resolvedCallee: String,
        args: String,
        context: TranspilerContext,
        argIsSubstituted: Boolean = false,
    ): String {
        // with(receiver) { ... } → (function(self) body end)(receiver)
        if (e.isScopeFunctionCall("with") && e.valueArguments.isNotEmpty()) {
            val receiverExpression = transpileExpression(e.valueArguments[0].getArgumentExpression(), context)
            val lambda =
                e.lambdaArguments.firstOrNull()?.getLambdaExpression()
                    ?: (e.valueArguments.getOrNull(1)?.getArgumentExpression() as? KtLambdaExpression)
            if (lambda != null) {
                val outerIndent = writer.indentOf(writer.currentIndent)
                writer.indent()
                val body = transpileBody(lambda.bodyExpression, context)
                writer.dedent()
                return "(function(${rebindingAliasInside(lambda)})\n$body\n${outerIndent}end)($receiverExpression)"
            }
        }

        // run { ... } → (function() body end)()
        // Note: in Kotlin PSI, e.valueArguments includes trailing lambda arguments.
        // A bare `run { ... }` has no explicit args and exactly one trailing lambda.
        if (e.isScopeFunctionCall("run")) {
            val lambda = e.lambdaArguments.firstOrNull()?.getLambdaExpression()
            val hasOnlyLambdaArgs = e.valueArguments.size == e.lambdaArguments.size
            if (lambda != null && hasOnlyLambdaArgs) {
                val outerIndent = writer.indentOf(writer.currentIndent)
                writer.indent()
                val body = transpileBody(lambda.bodyExpression, context)
                writer.dedent()
                return "(function()\n$body\n${outerIndent}end)()"
            }
        }

        // Scalar minOf/maxOf(a, b, …) → ktox_math.min/max (variadic). Auto-imported (no import to key
        // off, unlike kotlin.math), so mapped unconditionally for the top-level no-lambda form; the
        // collection form (`receiver.minOf { … }`) is a dot-qualified call handled elsewhere.
        // maxOf / minOf over Comparables that are not numbers (core's COMPARABLE_MINMAX): by compareTo - or by the
        // comparer the call was given (core's COMPARATOR_ARGUMENT), which goes first.
        e.getUserData(KtoxLoweringPass.COMPARABLE_MINMAX)?.let { name ->
            val values = e.valueArguments.mapNotNull { it.getArgumentExpression() }
            val comparator = values.firstOrNull { it.getUserData(KtoxLoweringPass.COMPARATOR_ARGUMENT) == true }
            if (comparator != null) {
                val rendered = (listOf(comparator) + values.filter { it !== comparator }).joinToString(", ") { transpileExpression(it, context) }
                return "ktox_${name}ValuesWith($rendered)"
            }
            return "ktox_${name}Comparables($args)"
        }
        if (calleeRef != null &&
            resolvedCallee in KotlinMetadata.SCALAR_MINMAX_FUNCTIONS &&
            e.isStdlibEligibleCall() &&
            e.lambdaArguments.isEmpty()
        ) {
            return "ktox_math.${KotlinMetadata.SCALAR_MINMAX_FUNCTIONS[resolvedCallee]}($args)"
        }

        // Kotlin `repeat(n) { … }` — `repeat` is a Lua KEYWORD, so the generic bare-call
        // emission was a load-time syntax error; route through the runtime helper (the arg
        // list already renders `n, function(…) … end` correctly - only the callee was wrong).
        // `runCatching { ... }` rides the same gate: the runtime's Result over the block (KtoxResult, ktox-lib.lua).
        if (calleeRef != null && (resolvedCallee == "repeat" || resolvedCallee == "runCatching") && e.isStdlibEligibleCall() &&
            e.lambdaArguments.isNotEmpty()
        ) {
            return if (resolvedCallee == "repeat") "ktox_repeat_n($args)" else "ktox_runCatching($args)"
        }

        // Kotlin stdlib function call (e.g. sqrt(x) from import kotlin.math.*).
        val stdlibLua = stdlibCallMappings[resolvedCallee]
        if (calleeRef != null && stdlibLua != null && e.isStdlibEligibleCall()) {
            return if (args.isEmpty()) "$stdlibLua()" else "$stdlibLua($args)"
        }

        // Kotlin SET factories → dedupe factory (checked before LIST_CONSTRUCTORS, which also
        // contains them): a plain array literal silently loses Set semantics — `setOf("a","b","a")`
        // must have 2 elements. The elements pass as ONE table literal: a vararg call breaks
        // past ~200 elements (Lua 5.1 register limit, KTOX-ISSUES #56).
        if (calleeRef != null && resolvedCallee in KotlinMetadata.SET_CONSTRUCTORS &&
            e.isStdlibEligibleCall()
        ) {
            // The construction face of the element comparer gates: the call's own RESULT type is
            // the one place a builder names the element it dedupes. Null for scalars and classpath
            // element types, so the common factory stays byte-identical.
            val eq = elementComparerExpression(callResultNode(e), fileTranspiler?.resolution)
            // A sorted set keeps its elements in the order its comparer gives them, whatever order they were
            // written in and whatever is added later - an empty one too. The overload the frontend bound says
            // whether the first argument is the comparer or the first element.
            if (resolvedCallee in KotlinMetadata.SORTED_SET_CONSTRUCTORS) {
                return sortedFactoryCall("ktox_sortedSetOf", e, eq, context)
            }
            // An empty set is a set: the runtime marks the array it answers, which `add` through a
            // MutableCollection and `is Set` on an Any ask for.
            if (args.isEmpty()) return "ktox_setOf({})"
            return if (eq != null) "ktox_setOf({$args}, $eq)" else "ktox_setOf({$args})"
        }

        // listOfNotNull → compacting factory. VARARGS, not a table literal (unlike every other
        // constructor here): `{a, nil, c}` has an UNDEFINED length in lua, which is precisely the
        // hazard this factory exists to remove; `select("#", ...)` counts the holes exactly.
        // The sized factories arrive HERE. Core routes every stdlib-eligible call to the function path and
        // stamps these eligible, so the rendering that lived only on the constructor path was unreachable:
        // `IntArray(3)` and `List(3, function(it) … end)` went out verbatim, calls to globals no lua runtime
        // defines. Gated on eligibility here, where a user's own `fun List(…)` would also arrive.
        if (calleeRef != null && e.isStdlibEligibleCall()) {
            sizedFactoryCall(e, resolvedCallee, context)?.let { return it }
        }

        // Emitting the bare name was a nil global call at runtime (pocket2 KTOX-ISSUES #177).
        if (calleeRef != null && resolvedCallee in KotlinMetadata.NOT_NULL_LIST_CONSTRUCTORS &&
            e.isStdlibEligibleCall()
        ) {
            return if (args.isEmpty()) "{}" else "ktox_listOfNotNull($args)"
        }

        // setOfNotNull: the nulls dropped through ktox_listOfNotNull, whose varargs count a nil a table
        // literal would lose, then the set built as setOf builds it, deduped through the element comparer
        // when the element compares structurally.
        if (calleeRef != null && resolvedCallee in KotlinMetadata.NOT_NULL_SET_CONSTRUCTORS &&
            e.isStdlibEligibleCall()
        ) {
            if (args.isEmpty()) return "ktox_setOf({})"
            val eq = elementComparerExpression(callResultNode(e), fileTranspiler?.resolution)
            return if (eq != null) {
                "ktox_setOf(ktox_listOfNotNull($args), $eq)"
            } else {
                "ktox_setOf(ktox_listOfNotNull($args))"
            }
        }

        // The comparator FACTORIES. `xs.sortedWith(compareBy { it.n })` emitted the bare name, and
        // NOTHING defined it in any runtime — `attempt to call a nil value` — while `sortedWith`
        // itself was lowered and correct, so the sort was unreachable by its only idiomatic argument.
        if (calleeRef != null && resolvedCallee in KotlinMetadata.COMPARATOR_FACTORIES &&
            e.isStdlibEligibleCall()
        ) {
            return if (args.isEmpty()) "ktox_$resolvedCallee()" else "ktox_$resolvedCallee($args)"
        }

        // `arrayOfNulls<T>(n)` is LENGTH-driven, so it cannot render as the element list every other
        // factory does. It emitted the bare name — a nil global call.
        //
        // A lua table of nils has an UNDEFINED `#`, so the slots are filled with the null sentinel: the length is
        // right and every unwritten slot reads back as the null Kotlin put there.
        if (calleeRef != null && resolvedCallee == KotlinMetadata.ARRAY_OF_NULLS && e.isStdlibEligibleCall()) {
            val negative = KotlinMetadata.NEGATIVE_SIZE_EXCEPTIONS.getValue(KotlinMetadata.ARRAY_OF_NULLS)
            return "ktox_filledList($args, ktox_null, \"$negative\")"
        }

        // Kotlin collection / array constructors → Lua table literal {args}.
        if (calleeRef != null && resolvedCallee in KotlinMetadata.LIST_CONSTRUCTORS &&
            e.isStdlibEligibleCall()
        ) {
            // A `*spread` argument is a KOTLIN syntactic fact the argument TEXT cannot recover:
            // `listOf(*arr)` rendered `{arr}` — a ONE-element list whose single element is the array,
            // silently, with every index read wrong from there. A lua table constructor cannot splice,
            // so the spread forms build through a helper instead.
            val spreadParts = listConstructorSpreadParts(e, context, args.takeIf { argIsSubstituted })
            if (spreadParts != null) return spreadParts
            return "{$args}"
        }

        // Kotlin map constructors → ktox_mapOf({{key, value}, ...}) — an ORDERED map, its
        // entries in ONE table: a call caps at ~250 ARGUMENTS on lua 5.1, and config maps are bigger.
        //
        // The `{[k] = v}` literal put each entry in the table's HASH part, so every iteration
        // face walked pairs() order where Kotlin's mapOf is a LinkedHashMap: `mapOf("b" to 1,
        // "a" to 2).keys.joinToString(",")` answered hash order, silently. ktox_mapOf keeps an
        // insertion-ordered key list in the map's METATABLE (the raw table stays wire-plain),
        // and each key/value still renders exactly once. A Pair VALUE argument already renders
        // as the same {k, v} record the helper takes — which also fixes `mapOf(pairVariable)`,
        // previously spliced into the literal as an ARRAY element.
        if (calleeRef != null && resolvedCallee in KotlinMetadata.MAP_CONSTRUCTORS &&
            e.isStdlibEligibleCall()
        ) {
            // `mapOf(*pairs)` spliced the ARRAY in as one entry — the list-factory spread bug's
            // map face (lists got listConstructorSpreadParts; maps never did). Each spread operand
            // is already an array of the same {k, v} records a Pair renders as, so the entries
            // table is the concatenation of the plain runs and the spread operands.
            if (!argIsSubstituted && e.valueArguments.any { it.getSpreadElement() != null }) {
                val entriesTable = mapConstructorSpreadEntries(e, context)
                keyComparerExpression(callResultNode(e), fileTranspiler?.resolution)?.let { eq ->
                    return "ktox_pairsToMap($entriesTable, $eq)"
                }
                return "ktox_mapOf($entriesTable)"
            }
            // A substituted argument carries a Pair VALUE, never the `k to v` literal the entry
            // renderer reads for — a `?.` chain cannot BE that literal — so it renders as the
            // argument it is.
            val entries =
                if (argIsSubstituted) {
                    args
                } else {
                    e.valueArguments.joinToString(", ") { arg ->
                        val argExpression = arg.getArgumentExpression()
                        if (argExpression is KtBinaryExpression &&
                            argExpression.operationReference.text == "to" &&
                            argExpression.getUserData(KtoxLoweringPass.RESOLVED_CALLEE)?.isProgramDeclaration != true
                        ) {
                            "{${transpileExpression(argExpression.left, context)}, " +
                                "${transpileExpression(argExpression.right, context)}}"
                        } else {
                            transpileExpression(argExpression, context)
                        }
                    }
                }
            // A sorted map keeps its keys in the order its comparer gives them, on every later put too.
            if (resolvedCallee in KotlinMetadata.SORTED_MAP_CONSTRUCTORS) {
                val keyEq = keyComparerExpression(callResultNode(e), fileTranspiler?.resolution)
                return sortedFactoryCall("ktox_sortedMapOf", e, keyEq, context)
            }
            // The construction face of the KEY comparer gate: with record keys the dedupe must
            // see the pairs IN SOURCE ORDER for the last value to win the way LinkedHashMap's
            // contract says. ktox_pairsToMap builds the same ordered map.
            if (!argIsSubstituted && e.valueArguments.isNotEmpty()) {
                keyComparerExpression(callResultNode(e), fileTranspiler?.resolution)?.let { eq ->
                    return "ktox_pairsToMap({$entries}, $eq)"
                }
            }
            return if (entries.isEmpty()) "ktox_mapOf()" else "ktox_mapOf({$entries})"
        }

        // Kotlin's `require(cond)` collides with lua's module LOADER: a SATISFIED precondition
        // aborted the caller with "string expected, got boolean". The classified stdlib call
        // renames to the lib helper; check/checkNotNull/requireNotNull are lib globals under
        // their own names (KTOX-ISSUES #284 — a user function named `require` still claims the
        // call through the classification, as ever).
        if (calleeRef != null && resolvedCallee == "require" && e.isStdlibEligibleCall()) {
            return "ktox_require_that($args)"
        }

        // A call THROUGH A LOCAL the frontend bound to an EXTENSION `operator fun invoke`
        // ([KtoxLoweringPass.LOCAL_INVOKE]) is the extension's free face, receiver first —
        // `Voice2_invoke(v, 4)`, the name its declaration emitted under. The by-type overload
        // lookup below answers `v:invoke(4)`, a method no receiver carries, and a jar-declared
        // invoke would reach the plain `v(4)`: a call on a table with no `__call`.
        if (calleeRef != null && e.isLocalInvokeCall()) {
            boundExtensionFreeFace(e)?.let { return freeExtensionCall(it, resolvedCallee, args) }
        }
        val invokeOverload = resolveUnaryOverload(KotlinInfix.INVOKE, resolvedCallee, e.calleeExpression)
        if (invokeOverload != null) return "$resolvedCallee:invoke($args)"

        rejectUnloweredStandardLibraryCall(e, calleeName ?: resolvedCallee)
        return "${implicitReceiverCallee(e, calleeRef, calleeName, resolvedCallee) ?: resolvedCallee}($args)"
    }

    /**
     * How a BARE call must address the member it actually targets — `Sizes.measure`, `Sizes:measure`
     * or `self:measure` — or null when the callee really is a free function.
     *
     * ONE answer for EVERY render path: this used to be three blocks the null-safe-chain branch
     * never reached, and it spliced the raw name `measure(__t1)` — a lua global nothing defines —
     * beside a correct `Sizes.measure(a)` from the identical call one argument to the left
     * (KTOX-ISSUES #217). Every caller now comes through [renderBareCall], which asks this once.
     *
     * Separators mirror the DEFINITION side's #152 keying: a plain object defines DOT members, an
     * instance-like one (it has supertypes) defines COLON members, and a dot call against a colon
     * definition shifts every argument by one.
     */
    private fun implicitReceiverCallee(
        e: KtCallExpression,
        calleeRef: KtNameReferenceExpression?,
        calleeName: String?,
        resolvedCallee: String,
    ): String? {
        if (calleeRef == null || calleeName == null) return null
        // The frontend bound the call to a top-level or local function: no receiver, whatever the
        // enclosing declaration declares under the name.
        if (bareCallIsFree(e)) return null
        // Implicit-this member detection keys on the SOURCE name (the lowering stamp) — the tree
        // callee may already carry the final native name.
        val sourceCallee = e.sourceCalleeName() ?: calleeName
        // The member the FRONTEND bound the call to, reached through the declaration's own `this`:
        // its emitted name is the descriptor's, and its receiver is the object's own table when the
        // declaration is a named object — colon when the object is an instance of its supertype
        // (its members define colon, #152), dot for a plain object's own — else `self`. The by-name
        // walks below — the object body scan, the classpath matcher, the source supertype scan —
        // answer only for a call the frontend did not bind, or bound through a receiver no `self`
        // here names; for a bound one they picked whichever same-named sibling was listed first,
        // and beside `@NativeName` siblings that is another overload's name.
        implicitThisMemberName(e)?.let { member ->
            staticObjectName?.let { objName ->
                val instanceLike =
                    (ownerClass as? KtObjectDeclaration)
                        ?.let { !it.isCompanion() && it.superTypeListEntries.isNotEmpty() } == true
                return "$objName${if (instanceLike) ":" else "."}$member"
            }
            rejectSelfBeforeSelf(e)
            return "self:$member"
        }
        // Inside a singleton `object`: an unqualified call would hit a non-existent global. The
        // SOURCE name finds the member; the resolved callee is what the object's table holds.
        staticObjectMethodReceiver(calleeRef, sourceCallee)?.let { objName ->
            val instanceLike =
                (ownerClass as? KtObjectDeclaration)
                    ?.let { !it.isCompanion() && it.superTypeListEntries.isNotEmpty() } == true
            return "$objName${if (instanceLike) ":" else "."}$resolvedCallee"
        }
        if (staticObjectName != null) {
            // An object's bare call to an INHERITED member: the singleton IS the instance, so the
            // receiver is its own global table. Bailing here emitted the call as a bare nil global
            // (pocket2 KTOX-ISSUES #260: Sandstorm's residual called the WeatherEffect-inherited
            // chip() and crashed the field tick). Colon always: an inherited member implies a
            // supertype, whose members are defined colon-style.
            ownerInheritedFunctionNativeName(sourceCallee)?.let { return "$staticObjectName:$it" }
            return null
        }
        // The lowering may have ALREADY resolved an overload rename into the TREE callee — that
        // answer is arg-aware; the by-name member lookups below are not. Honor it whenever the
        // SOURCE name is a member here (own or inherited): a renamed member call is still a
        // member call (`self:objective_spec(...)` for a base-declared @NativeName overload).
        if (calleeName != sourceCallee &&
            (ownerDeclaresMemberFunction(sourceCallee) || ownerInheritedFunctionNativeName(sourceCallee) != null)
        ) {
            rejectSelfBeforeSelf(e)
            return "self:$calleeName"
        }
        // Inside a class, a bare call to a member function targets the implicit receiver and must be
        // `self:Method(...)`. `self` is the method's receiver param (an upvalue inside nested lambdas).
        // Inherited from a compiled supertype (e.g. AbilityLua.getSpecialValueFor →
        // GetSpecialValueFor): the rename doesn't see inherited members, so it resolves here.
        ownerInheritedFunctionNativeName(sourceCallee)?.let {
            rejectSelfBeforeSelf(e)
            return "self:$it"
        }
        // Declared in this class's own body: the native name (if any) is already in resolvedCallee.
        if (ownerDeclaresMemberFunction(sourceCallee)) {
            rejectSelfBeforeSelf(e)
            return "self:$resolvedCallee"
        }
        // A bare INVOKE of a member PROPERTY (`firstDate { ... }` on a handle val): the field
        // IS the callable — dot access + value call, dispatched by the emitted class's __call.
        if (e.getUserData(KtoxLoweringPass.OPERATOR_INVOKE_CALL) == true &&
            ownerDeclaresMemberProperty(sourceCallee)
        ) {
            rejectSelfBeforeSelf(e)
            return luaDot("self", sourceCallee)
        }
        return null
    }

    /**
     * `recv.value(args)` where the class of the property `value` has an `operator fun invoke` (core's
     * OPERATOR_INVOKE_CALL): that member, called on the [value] read. The plain call `recv.value(args)` needs a `__call`
     * on the value's own class table, which lua looks up raw: a class that INHERITS its invoke, from a base class or an
     * interface, has none, and neither has an object expression.
     */
    private fun operatorInvokeOn(
        value: String,
        call: KtCallExpression,
        args: String,
    ): String {
        val callee = call.getUserData(KtoxLoweringPass.RESOLVED_CALLEE)
        val member = callee?.memberEmission?.name ?: KotlinInfix.INVOKE
        // A named object's members take no `self`.
        val static = callee?.staticOwner?.let { !it.instanceLike && !it.hostMade } == true
        return if (static) "${luaDot(value, member)}($args)" else luaMethodCall(value, member, args)
    }

    /**
     * Transpiles a confirmed constructor call into Lua syntax.
     * Called exclusively by [KtExpressionTranspiler.transpileCall] after it has:
     * - Confirmed the call is a constructor via [isConstructorCall]
     * - Checked for and found no annotation-driven [KtClassTranspiler] override
     *
     * Handles Lua-specific mappings for well-known Kotlin types (Regex, Pair,
     * Random, datetime), then falls back to `ClassName:new(args)`.
     *
     * Example: `MyClass(arg1, arg2)` → `MyClass:new(arg1, arg2)`
     */
    override fun transpileConstructorCall(
        e: KtCallExpression,
        context: TranspilerContext,
    ): String {
        val calleeRef = e.calleeExpression as? KtNameReferenceExpression
        val callee = calleeRef?.getReferencedName() ?: transpileExpression(e.calleeExpression, context)
        val args = transpileArgs(e, context)

        // An implicit `operator fun invoke` mis-caught by the uppercase naming heuristic in
        // [isConstructorCall] (`QUEST_X(...)` on a SCREAMING_CASE handle val): the source class's
        // emitted `__call` answers the plain VALUE-call form. The `:new` this used to emit
        // constructed a silent throwaway instead of invoking the value.
        if (e.getUserData(KtoxLoweringPass.OPERATOR_INVOKE_CALL) == true) {
            return "$callee($args)"
        }

        // A TreeMap / TreeSet (core's SORTED_CONSTRUCTION): the runtime's sorted map or set, ordered by what core said.
        e.getUserData(KtoxLoweringPass.SORTED_CONSTRUCTION)?.let { built ->
            val argument = e.valueArguments.singleOrNull()?.getArgumentExpression()?.let { transpileExpression(it, context) }
            val map = built.kind == com.isycat.ktox.core.SortedConstruction.Kind.MAP
            return when (built.argument) {
                com.isycat.ktox.core.SortedConstruction.Argument.NONE ->
                    if (map) "ktox_sortedMapOf(nil)" else "ktox_toSortedSetWith({}, nil)"
                com.isycat.ktox.core.SortedConstruction.Argument.COMPARATOR ->
                    if (map) "ktox_sortedMapOf(nil, $argument)" else "ktox_toSortedSetWith({}, $argument)"
                com.isycat.ktox.core.SortedConstruction.Argument.COPY ->
                    if (map) "ktox_toSortedMapWith($argument, nil)" else "ktox_toSortedSetWith($argument, nil)"
                com.isycat.ktox.core.SortedConstruction.Argument.SORTED_COPY ->
                    if (map) "ktox_sortedCopyOfMap($argument)" else "ktox_sortedCopyOfSet($argument)"
            }
        }

        // A standard library exception (core's STDLIB_EXCEPTION_ARGUMENTS): the typed error value, built where it is
        // constructed, with its message and its cause. No lua class exists to `:new`.
        e.getUserData(KtoxLoweringPass.STDLIB_EXCEPTION_ARGUMENTS)?.let { arguments ->
            val type = (e.calleeExpression as? KtNameReferenceExpression)?.getReferencedName()
            val supertypes = type?.let { KotlinMetadata.EXCEPTION_SUPERTYPES[it] }
            if (type != null && supertypes != null) {
                val message = arguments.message?.let { transpileExpression(it, context) } ?: "nil"
                val cause = arguments.cause?.let { ", " + transpileExpression(it, context) }.orEmpty()
                return "ktox_exception(\"$type\", $message, {${supertypes.joinToString(", ") { "$it = true" }}}$cause)"
            }
        }
        // Apply known Lua mappings for well-known Kotlin constructor types.
        tryTranspileAsKnownConstructor(e, callee, args, context)?.let { return it }

        // A classpath data class with NO transpiled Lua artifact (types-jar value shape) never
        // exists in the emitted program (`X:new` would crash) — core classified the construction
        // with per-argument keys, so it renders as a table literal. A class the symbol index KNOWS
        // (e.g. a sibling module's jar bundling its transpiled output) constructs normally below.
        e.getUserData(KtoxLoweringPass.EXTERNAL_DATA_LITERAL)?.let { info ->
            if (fileTranspiler?.hasTranspiledSymbol(info.fqn) != true) {
                val values =
                    e.valueArguments.mapNotNull { arg ->
                        arg.getArgumentExpression()?.let { transpileExpression(it, context) }
                    }
                return info.keys
                    .zip(values)
                    .joinToString(", ", "{ ", " }") { (key, value) -> "$key = $value" }
            }
        }

        // External engine "struct" types have no transpiled Lua class to `:new`,
        // and the engine API wants a plain table — lower the constructor to a table literal built from its
        // (named) arguments.
        if (fileTranspiler?.isSkipRequireType(callee) == true) {
            val entries =
                e.valueArguments.joinToString(", ") { arg ->
                    val value = arg.getArgumentExpression()?.let { transpileExpression(it, context) } ?: "nil"
                    val name = arg.getArgumentName()?.asName?.asString()
                    if (name != null) "$name = $value" else value
                }
            return "{ $entries }"
        }

        // Default Lua constructor: ClassName:new(args)
        return "$callee:new($args)"
    }

    /**
     * Kotlin's SIZED collection FACTORIES — `List(n) { init }`, `MutableList(n) { … }`, `Array(n) { … }` and the
     * primitive `IntArray(n)` family ([KotlinMetadata.SIZED_COLLECTION_FACTORIES]); null for any other [callee].
     * They LOOK like constructors and are not: the default `Array:new(3, fn)` indexes a nil global, and in JS
     * `new Array(3, fn)` is the TWO-element array [3, fn] — no throw, wrong length AND wrong contents.
     *
     * `init` receives the KOTLIN 0-based index, like every *Indexed helper. Each of `n` and `init` appears exactly
     * once in every shape.
     */
    private fun sizedFactoryCall(
        e: KtCallExpression,
        callee: String,
        context: TranspilerContext,
    ): String? {
        if (!KotlinMetadata.SIZED_COLLECTION_FACTORIES.containsKey(callee)) return null
        // The zero core names may be a CHARACTER, which only this target knows how to write.
        val zero = KotlinMetadata.SIZED_COLLECTION_FACTORIES[callee]?.let { luaCharLiteral(it) }
        val size = e.valueArguments.firstOrNull { it !is org.jetbrains.kotlin.psi.KtLambdaArgument }
        val sizeArg = size?.getArgumentExpression()?.let { transpileExpression(it, context) } ?: "0"
        val init =
            e.lambdaArguments.firstOrNull()?.getLambdaExpression()
                ?: e.valueArguments
                    .lastOrNull()
                    ?.getArgumentExpression()
                    ?.takeIf { it is KtLambdaExpression }
        // A negative size throws what Kotlin/JVM throws for THIS factory, which core names.
        val negative = KotlinMetadata.NEGATIVE_SIZE_EXCEPTIONS.getValue(callee)
        if (init != null) return "ktox_initList($sizeArg, ${transpileExpression(init, context)}, \"$negative\")"
        // No initializer: only the primitive array kinds have that form, and the fill is the
        // element type's ZERO — a table of nils has an undefined `#`.
        return zero?.let { "ktox_filledList($sizeArg, $it, \"$negative\")" }
    }

    /**
     * Checks whether [callee] maps to a well-known Kotlin type with a Lua-specific
     * constructor representation (Regex, Pair, Random, or kotlinx.datetime types).
     * Returns the Lua output string if a mapping was found, or `null` otherwise.
     */
    private fun tryTranspileAsKnownConstructor(
        e: KtCallExpression,
        callee: String,
        args: String,
        context: TranspilerContext,
    ): String? {
        // Kotlin's Regex(pattern[, option]) (core's REGEX_VALUE): the runtime's Regex, a backtracking engine of
        // ktox-lib's own - lua's patterns are not regex (`%` escapes, no alternation, `\d` a literal d).
        if (callee == "Regex" && e.getUserData(KtoxLoweringPass.REGEX_VALUE) != null) {
            val pattern = transpileExpression(e.valueArguments[0].getArgumentExpression(), context)
            return "ktox_Regex($pattern${luaRegexFlags(e)})"
        }

        // Kotlin Pair(a, b) / Triple(a, b, c) → the SAME literal the infix `to` renders.
        //
        // `Pair` was special-cased here and `Triple` was not, so `Triple(1, 2, 3)` emitted
        // `Triple:new(1, 2, 3)` — a colon call on a class that exists in no lua runtime, `attempt to
        // index a nil value`. Two spellings of one value must render one shape, and the arities now
        // come from a registry both emitters read.
        KotlinMetadata.TUPLE_CLASS_CONSTRUCTORS[callee]?.let { arity ->
            if (e.valueArguments.size == arity) {
                // Slot by NAME where the call site named it — `Pair(second = 2, first = 1)` is
                // legal Kotlin and a purely positional read would swap the components.
                val slots = KotlinMetadata.TUPLE_CLASS_COMPONENTS.getValue(callee)
                val positional = e.valueArguments.filter { it.getArgumentName() == null }
                var nextPositional = 0
                val rendered =
                    slots.map { slotName ->
                        val named =
                            e.valueArguments.firstOrNull {
                                it.getArgumentName()?.asName?.identifier == slotName
                            }
                        val arg = named ?: positional.getOrNull(nextPositional++)
                        transpileExpression(arg?.getArgumentExpression(), context)
                    }
                // The runtime's own type (ktox_Pair / ktox_Triple): the array under the type's metatable, so `==`,
                // a list's membership and the printed form are Kotlin's. A call can be indexed or dotted directly.
                val factory =
                    when (callee) {
                        "Pair" -> "ktox_pairOf"
                        "Triple" -> "ktox_tripleOf"
                        else -> "ktox_indexedValue"
                    }
                return "$factory(${rendered.joinToString(", ")})"
            }
        }

        // Kotlin's sized factories, should one arrive on this path. No stdlib-eligibility gate, matching
        // the Pair/Triple branch above: these are Kotlin BUILT-IN names, and the classification a member
        // call gets does not reach a constructor-shaped call.
        sizedFactoryCall(e, callee, context)?.let { return it }

        // Random(seed) constructor → ktox_random_new(seed) when kotlin.random is imported.
        if (callee == "Random" && stdlibReceiverMappings["Random"] == "ktox_random") {
            return "ktox_random_new($args)"
        }

        // Kotlin stdlib collection CLASS constructors: HashSet()/ArrayList()/HashMap() have no
        // transpiled Lua class, so the default `HashSet:new()` is a nil crash. Zero arguments
        // (or a single Int-literal capacity hint) → empty table; a single collection/map
        // argument → the matching copy helper.
        val collectionKind = KotlinMetadata.COLLECTION_CLASS_CONSTRUCTORS[callee]
        if (collectionKind != null && e.isStdlibEligibleCall()) {
            // The empty MAP forms construct the ordered map, like mutableMapOf() — a plain `{}`
            // would iterate in pairs() order forever.
            // And the empty SET forms the array the runtime marks as a set, like mutableSetOf().
            val empty =
                when (collectionKind) {
                    "mutableMapOf" -> "ktox_mapOf()"
                    "mutableSetOf" -> "ktox_setOf({})"
                    else -> "{}"
                }
            val singleArg = e.valueArguments.singleOrNull()?.getArgumentExpression()
            // The runtime's StringBuilder, with its initial text when one is given (a capacity is not text).
            if (collectionKind == KotlinMetadata.STRING_BUILDER_KIND) {
                val initial = singleArg?.takeUnless { it is KtConstantExpression }?.let { transpileExpression(it, context) } ?: ""
                return "ktox_StringBuilder($initial)"
            }
            if (e.valueArguments.isEmpty() || singleArg is KtConstantExpression) return empty
            if (singleArg != null) {
                val rendered = transpileExpression(singleArg, context)
                return when (collectionKind) {
                    // The copy constructors dedupe/key by the RESULT's own element/key type — the
                    // same construction face setOf takes, spelled `HashSet(xs)` / `HashMap(m)`.
                    "mutableSetOf" ->
                        elementComparerExpression(callResultNode(e), fileTranspiler?.resolution)
                            ?.let { "ktox_toSet($rendered, $it)" }
                            ?: "ktox_toSet($rendered)"
                    "mutableMapOf" ->
                        keyComparerExpression(callResultNode(e), fileTranspiler?.resolution)
                            ?.let { "ktox_toMap($rendered, $it)" }
                            ?: "ktox_toMap($rendered)"
                    else -> "ktox_toMutableList($rendered)"
                }
            }
            // Multi-arg forms (capacity + load factor) carry no lua-representable state.
            return empty
        }

        // kotlinx.datetime constructors: LocalDate(y,m,d), LocalDateTime(y,m,d,h,mi,s,ns),
        // LocalTime(h,mi,s,ns), DatePeriod(...), DateTimePeriod(...).
        val datetimeLua =
            when {
                stdlibReceiverMappings["LocalDate"] == "ktox_datetime.LocalDate" && callee == "LocalDate"
                -> "ktox_datetime.LocalDate.new"

                stdlibReceiverMappings["LocalDateTime"] == "ktox_datetime.LocalDateTime" &&
                    callee == "LocalDateTime" -> "ktox_datetime.LocalDateTime.new"

                stdlibReceiverMappings["LocalTime"] == "ktox_datetime.LocalTime" && callee == "LocalTime"
                -> "ktox_datetime.LocalTime.new"

                stdlibReceiverMappings["DatePeriod"] == "ktox_datetime.DatePeriod" && callee == "DatePeriod"
                -> "ktox_datetime.DatePeriod.new"

                stdlibReceiverMappings["DateTimePeriod"] == "ktox_datetime.DateTimePeriod" &&
                    callee == "DateTimePeriod" -> "ktox_datetime.DateTimePeriod.new"

                else -> null
            }
        if (datetimeLua != null) return "$datetimeLua($args)"

        return null
    }

    /**
     * [rendered], a `sum()`/`sumOf {}` answering an Int (core's INT_SUM), wrapped at 32 bits: the runtime sums doubles,
     * and `listOf(Int.MAX_VALUE, 1).sum()` answered 2147483648 where Kotlin wraps to Int.MIN_VALUE.
     */
    private fun wrappedIntSum(
        call: KtCallExpression,
        rendered: String,
    ): String = if (call.getUserData(KtoxLoweringPass.INT_SUM) == true) "ktox_wrap32($rendered)" else rendered

    /**
     * `x.toInt()` on an INTEGRAL number (core's NUMERIC_CONVERSION_FROM: a Long, or an Int already): Kotlin keeps the
     * low 32 bits, so `3000000000L.toInt()` is -1294967296 - where the runtime's ktox_toInt, right for a Double,
     * saturates. A Long's `toShort()`/`toByte()` keep their low bits the same way (3000000000L.toShort() is 24064),
     * through the runtime's wrap of an Int, which saturated a Long first. Null for every other conversion, which
     * keeps its route.
     */
    private fun integralToInt(
        call: KtCallExpression,
        receiver: String,
    ): String? {
        val answers = call.getUserData(KtoxLoweringPass.NUMERIC_CONVERSION) ?: return null
        val from = call.getUserData(KtoxLoweringPass.NUMERIC_CONVERSION_FROM) ?: return null
        if (from !in INTEGRAL_SOURCES) return null
        return when {
            answers == "Int" -> "ktox_wrap32($receiver)"
            from == "Long" && answers == "Short" -> "ktox_toShort(ktox_wrap32($receiver))"
            from == "Long" && answers == "Byte" -> "ktox_toByte(ktox_wrap32($receiver))"
            else -> null
        }
    }

    /**
     * The value a `++`/`--` on [operand] stores, as its type has it where core says so: wrapped at 32 bits for an Int
     * ([KtoxLoweringPass.INT_ARITHMETIC]), rounded for a Float ([KtoxLoweringPass.FLOAT_PRECISION]), the next or
     * previous character for a Char ([KtoxLoweringPass.CHAR_ARITHMETIC] - a one-character string, which lua's own
     * `+` refuses).
     */
    private fun steppedStore(
        e: org.jetbrains.kotlin.psi.KtUnaryExpression,
        operand: String,
        increment: Boolean,
    ): String {
        val step = if (increment) "$operand + 1" else "$operand - 1"
        return when {
            e.getUserData(KtoxLoweringPass.INT_ARITHMETIC) != null -> "ktox_wrap32($step)"
            e.getUserData(KtoxLoweringPass.FLOAT_PRECISION) != null -> "ktox_fround($step)"
            e.getUserData(KtoxLoweringPass.CHAR_ARITHMETIC) != null ->
                if (increment) "ktox_charPlus($operand, 1)" else "ktox_charMinus($operand, 1)"
            else -> step
        }
    }

    /**
     * The `++`/`--` [e] as lua's statement for it: the operand's rendering and `operand = <stepped>`, through an
     * `inc`/`dec` operator overload where the operand's class declares one, a setter where one answers for the
     * property, else the arithmetic.
     */
    private fun stepStatement(
        e: org.jetbrains.kotlin.psi.KtUnaryExpression,
        context: TranspilerContext,
    ): Pair<String, String> {
        val operand = transpileExpression(e.baseExpression, context)
        val increment = e.operationToken == KtTokens.PLUSPLUS
        // A step the frontend bound to the class's own inc / dec (core's USER_STEP) is that call.
        e.getUserData(KtoxLoweringPass.USER_STEP)?.let { step -> return operand to "$operand = $operand:$step()" }
        val methodName = KotlinMetadata.UNARY_OPERATOR_MAP[e.operationReference.text]
        val overload = methodName?.let { resolveUnaryOverload(it, operand, e.baseExpression) }
        if (overload != null) return operand to "$operand = $overload"
        incrementDecrementViaSetter(e.baseExpression, increment, context)?.let { return operand to it }
        return operand to "$operand = ${steppedStore(e, operand, increment)}"
    }

    /**
     * The `++`/`--` [e] where it stands. A statement is [stepStatement]'s. Where core says the step's VALUE is read
     * ([KtoxLoweringPass.STEP_VALUE_READ]) — an initializer, an argument, an operand, a return, a lambda's answer —
     * lua, which cannot assign inside an expression, runs the statement in a closure called in place, answering the
     * old value for a postfix step and the new one for a prefix step: evaluated exactly where the step stands, and
     * once.
     */
    private fun stepInPlace(
        e: org.jetbrains.kotlin.psi.KtUnaryExpression,
        context: TranspilerContext,
    ): String {
        val (operand, statement) = stepStatement(e, context)
        if (e.getUserData(KtoxLoweringPass.STEP_VALUE_READ) != true) return statement
        return if (e is KtPostfixExpression) {
            "(function() local __ktox_old = $operand; $statement; return __ktox_old end)()"
        } else {
            "(function() $statement; return $operand end)()"
        }
    }

    /**
     * Transpiles a prefix expression.
     * Example: `!flag` -> `not flag`
     */
    override fun transpilePrefix(
        e: KtPrefixExpression,
        context: TranspilerContext,
    ): String {
        if (e.operationToken == KtTokens.PLUSPLUS || e.operationToken == KtTokens.MINUSMINUS) return stepInPlace(e, context)
        val operand = transpileExpression(e.baseExpression, context)
        // A member operator the program declares (core's USER_UNARY_OPERATOR) is that member's call.
        e.getUserData(KtoxLoweringPass.USER_UNARY_OPERATOR)?.let { member ->
            return luaMethodCall(com.isycat.ktox.core.RenderedText.memberReceiver(operand), member, "")
        }

        // The operand grouped unless it is one primary expression (core's RenderedText): `- -d` was `--d`, a comment.
        return when (e.operationToken) {
            KtTokens.MINUS -> {
                val negated = "-" + com.isycat.ktox.core.RenderedText.prefixOperand("-", operand)
                // `-Int.MIN_VALUE` is Int.MIN_VALUE: the one negation that wraps (core's INT_ARITHMETIC).
                if (e.getUserData(KtoxLoweringPass.INT_ARITHMETIC) != null) "ktox_wrap32($negated)" else negated
            }

            KtTokens.PLUS -> {
                operand
            }

            KtTokens.EXCL -> {
                "not " + com.isycat.ktox.core.RenderedText.prefixOperand("not ", operand)
            }

            else -> {
                e.operationReference.text + com.isycat.ktox.core.RenderedText.prefixOperand(e.operationReference.text, operand)
            }
        }
    }

    /**
     * Transpiles a postfix expression.
     * Example: `i++` -> `i = i + 1`
     */
    override fun transpilePostfix(
        e: KtPostfixExpression,
        context: TranspilerContext,
    ): String {
        if (e.operationToken == KtTokens.PLUSPLUS || e.operationToken == KtTokens.MINUSMINUS) return stepInPlace(e, context)
        val operand = transpileExpression(e.baseExpression, context)
        val methodName = KotlinMetadata.UNARY_OPERATOR_MAP[e.operationReference.text]
        if (methodName != null) {
            resolveUnaryOverload(methodName, operand, e.baseExpression)?.let { return it }
        }

        return when (e.operationToken) {
            // Kotlin's `!!` CONTRACT is throw-on-null; the old no-op turned a guaranteed NPE
            // into nil flowing on into arithmetic and concats far from the cause (#226).
            KtTokens.EXCLEXCL -> {
                "ktox_notNull($operand)"
            }

            // remaining postfix forms pass through
            else -> {
                "$operand${e.operationReference.text}"
            }
        }
    }

    /**
     * `prop++` / `prop--` (postfix or prefix) on a getter/setter-backed property must go through the
     * SETTER, exactly like `prop += 1` does — otherwise the naive `x = x + 1` lowering emits
     * `recv:GetProp() = recv:GetProp() + 1`, which is invalid Lua (you can't assign to a function call).
     * Returns the setter-routed form (`recv:SetProp(recv:GetProp() + 1)`), or null when the operand is a
     * plain local/field (those fall through to the simple `x = x + 1`).
     */
    private fun incrementDecrementViaSetter(
        base: KtExpression?,
        isIncrement: Boolean,
        context: TranspilerContext,
    ): String? {
        if (base !is KtQualifiedExpression || base.selectorExpression !is KtNameReferenceExpression) return null
        val setter = resolveQualifiedPropertyAccess(base, isSetter = true, context) ?: return null
        if (!setter.isFunctionCall) return null
        val getter =
            resolveQualifiedPropertyAccess(base, isSetter = false, context)
                ?: PropertyAccessInfo(
                    (base.selectorExpression as KtNameReferenceExpression).getReferencedName(),
                    isFunctionCall = false,
                )
        val receiver = asExpression(base.receiverExpression, context)
        val getterExpr =
            when {
                getter.isFreeFunction -> "${getter.name}($receiver)"
                getter.isFunctionCall -> luaMethodCall(receiver, getter.name, "")
                else -> luaDot(receiver, getter.name)
            }
        val newVal = "$getterExpr ${if (isIncrement) "+" else "-"} 1"
        val write =
            if (setter.isFreeFunction) "${setter.name}($receiver, $newVal)" else "$receiver:${setter.name}($newVal)"
        return if (base is KtSafeQualifiedExpression) {
            "$receiver ~= nil and $write or nil"
        } else {
            write
        }
    }

    /**
     * Checks whether [operandExpr] resolves to a class in [operatorOverloadClasses] that
     * defines `operator fun [methodName]`.
     */
    private fun resolveUnaryOverload(
        methodName: String,
        operand: String,
        operandExpr: KtExpression?,
    ): String? {
        if (operatorOverloadClasses.isEmpty()) return null
        val ref = operandExpr as? KtNameReferenceExpression ?: return null
        val varName = ref.getReferencedName()
        val varType = ref.resolveLocalVariableType(varName)
        if (varType == null) return null
        val ops = operatorOverloadClasses[varType] ?: emptySet()
        if (methodName !in ops) return null
        return "$operand:$methodName()"
    }

    /**
     * Transpiles a lambda expression.
     * Example: `{ x -> x * 2 }` -> `function(x) return x * 2 end`
     */
    override fun transpileLambda(
        e: KtLambdaExpression,
        context: TranspilerContext,
    ): String {
        // A LIST-routed destructured lambda receives its element as ONE record argument —
        // unpack it like the destructuring for-loop over a record list (#91): positionally
        // for Pair/componentN records ({a, b}), by NAME for ktox_entries records
        // ({key = k, value = v}).
        val entryRecordDestructured = e.getUserData(ENTRY_RECORD_DESTRUCTURED_LAMBDA) == true
        val listDestructured =
            (entryRecordDestructured || e.getUserData(LIST_DESTRUCTURED_LAMBDA) == true) &&
                e.valueParameters.size == 1 &&
                e.valueParameters[0].destructuringDeclaration != null
        if (listDestructured) {
            val entries = e.valueParameters[0].destructuringDeclaration!!.entries
            writer.indent()
            val unpacks =
                entries
                    .mapIndexed { i, entry ->
                        val field = if (entryRecordDestructured) (if (i == 0) ".key" else ".value") else "[${i + 1}]"
                        "${writer.indentOf(writer.currentIndent)}local ${entry.name ?: "_"} = __ktox_e$field"
                    }.joinToString("\n")
            val body = transpileBody(e.bodyExpression, context)
            writer.dedent()
            return "function(${receiverLambdaParams(e, "__ktox_e")})\n$unpacks\n$body\n${writer.indentOf(writer.currentIndent)}end"
        }
        val params =
            if (e.valueParameters.isEmpty()) {
                // Kotlin's implicit lambda parameter, where core says the lambda takes it.
                if (e.takesImplicitIt()) "it" else ""
            } else {
                e.valueParameters.joinToString(", ") { param ->
                    // Destructuring entry: { (k, v) -> } → function(k, v)
                    // Lua's pairs() delivers key and value as separate arguments,
                    // so we expand the entries directly into the parameter list.
                    param.destructuringDeclaration
                        ?.entries
                        ?.joinToString(", ") { entry -> entry.name ?: "_" }
                        ?: (param.name ?: "_")
                }
            }
        // Start the body writer one level deeper than the current context so
        // that the body lines are properly indented when the lambda string is
        // embedded inside a writer.line() call.
        writer.indent()
        val body = transpileBody(e.bodyExpression, context)
        writer.dedent()
        // The closing `end` must align with the statement that opened the lambda,
        // i.e. at writer.currentIndent (not writer.currentIndent + 1).
        return "function(${receiverLambdaParams(e, params)})\n$body\n${writer.indentOf(writer.currentIndent)}end"
    }

    /**
     * [params], led by `self` when the lambda binds a receiver of its own (`T.() -> R`, the
     * frontend's [KtoxLoweringPass.RECEIVER_LAMBDA]): the caller passes the receiver as the first
     * argument (`script(scope)` / `scope.script()` alike), and `this` inside renders `self`.
     */
    private fun receiverLambdaParams(
        e: KtLambdaExpression,
        params: String,
    ): String {
        // A scope function's block is rendered by its own shape above, receiver and all.
        if (e.thisRebinding() !is ThisRebinding.ReceiverLambda) return params
        val alias = rebindingAliasInside(e)
        return if (params.isEmpty()) alias else "$alias, $params"
    }

    /**
     * A local `fun loc() { … }` declares `local function loc(...)` in the body it sits in, through
     * this transpiler — the enclosing class stays its owner, so a bare member call inside it
     * renders `self:member(...)` with `self` an upvalue, the way the surrounding body renders it.
     * The file-level default context has no owner, and emitted the member call as a bare nil global.
     */
    override fun transpileLocalFunctionDeclaration(
        e: KtNamedFunction,
        context: TranspilerContext,
    ) {
        LuaFunctionTranspiler.transpile(e, context)
    }

    override fun transpileAnonymousFunction(
        e: KtNamedFunction,
        context: TranspilerContext,
    ): String {
        val params = e.valueParameters.joinToString(", ") { it.name ?: "_" }
        writer.indent()
        val innerWriter = getTranspilerWriter().createInnerWriter()
        val bodyTranspiler = makeInner(innerWriter)
        // #142: context-routed statements must follow the body into the inner writer.
        val bodyContext = context.makeInner(innerWriter, bodyTranspiler)
        val blockBody = e.bodyBlockExpression
        if (blockBody != null) {
            // A block body uses explicit `return`s (NOT an implicit last-statement return like a lambda).
            blockBody.statements.forEach { bodyTranspiler.transpile(it, bodyContext) }
        } else {
            // Expression body `fun(x) = expr` returns its value.
            e.bodyExpression?.let { bodyTranspiler.transpileStatementAsImplicitReturn(it, bodyContext) }
        }
        val body = innerWriter.toString().trimEnd()
        writer.dedent()
        return "function($params)\n$body\n${writer.indentOf(writer.currentIndent)}end"
    }

    /**
     * Transpiles an array access expression.
     * Example: ```arr[i]``` -> `arr[i]`
     */
    /**
     * A lua index target that is a CONSTRUCTOR needs parentheses: `{1, 2}[1]` does not parse, and
     * the file it is in fails to load entirely. `({1, 2})[1]` does.
     *
     * Reached by indexing a literal straight off — `listOf("a", "b")[1]`, `mapOf(k to v)[k]` — which
     * is ordinary Kotlin.
     */
    private fun parenthesizeIndexTarget(target: String): String =
        if (target.startsWith("{") && target.endsWith("}")) "($target)" else target

    override fun transpileArrayAccess(
        e: KtArrayAccessExpression,
        context: TranspilerContext,
    ): String {
        val arrayExpr = e.arrayExpression
        // resolveArrayReceiverType handles bare-name / this receivers; getReceiverFqn covers a
        // qualified receiver (e.g. `GameConfig.ELITE_NAMES[i]`). Their answer only STANDS when it
        // names an indexable type: for a bare name with an unknown type getReceiverFqn falls back
        // to the VARIABLE NAME, and that non-null wrong answer is how a local initialized from a
        // USER function call (`val players = activePlayers()`) silently skipped the 0→1 index
        // conversion — `players[(tier - 1) % players.size]` read players[0], nil in every lobby
        // (pocket2 -toasttest). Anything else asks the FRONTEND, generics stripped BEFORE the
        // simple-name extraction below (which cuts at the last dot and would otherwise keep the
        // type argument's tail).
        val nameResolved = e.resolveArrayReceiverType(ownerClass) ?: getReceiverFqn(arrayExpr)
        val nameSimple = nameResolved?.substringAfterLast('.')?.substringBefore('<')?.trimEnd('?')?.trim()
        val resolvedVarType =
            if (nameSimple in LIST_INDEX_TYPES || nameSimple == "String" || nameSimple == "CharSequence") {
                nameResolved
            } else {
                arrayExpr
                    ?.let { com.isycat.ktox.core.KtoxAnalysis.typeFqnOf(it) }
                    ?.substringBefore('<')
                    ?: nameResolved
            }
        val arr = transpileExpression(arrayExpr, context)

        // Check if we are on the left-hand side of an assignment.
        // We do this by checking if our parent is a KtBinaryExpression with token EQ
        // and we are its 'left' child.
        var p: org.jetbrains.kotlin.com.intellij.psi.PsiElement? = e.parent
        while (p is org.jetbrains.kotlin.psi.KtQualifiedExpression) {
            p = p.parent
        }
        val isLhsOfAssignment =
            p is KtBinaryExpression && p.operationToken == KtTokens.EQ &&
                (
                    p.left == e ||
                        (p.left as? org.jetbrains.kotlin.psi.KtQualifiedExpression)?.selectorExpression == e
                )

        // Indexed read on a SINGLETON OBJECT declaring `operator fun get` (#160): route
        // through the operator with the DEF-side separator (dot for a plain object) — a raw
        // bracket read on the object's own table bypasses it, and the class-typed branch
        // below would colon-call a dot def (argument shift). Objects check FIRST.
        if (!isLhsOfAssignment) {
            objectIndexOperatorTarget(arrayExpr, "get")?.let { obj ->
                val sep = if (obj.superTypeListEntries.isEmpty()) "." else ":"
                val indices = e.indexExpressions.joinToString(", ") { transpileExpression(it, context) }
                return "$arr${sep}get($indices)"
            }
        }

        if (!isLhsOfAssignment && resolvedVarType != null &&
            "get" in (
                operatorOverloadClasses[resolvedVarType]
                    ?: emptySet()
            )
        ) {
            val indices = e.indexExpressions.joinToString(", ") { transpileExpression(it, context) }
            return "$arr:get($indices)"
        }

        val indexText = e.indexExpressions.joinToString("][") { transpileExpression(it, context) }
        // Kotlin List/Array indices are 0-based; Lua tables are 1-based. Convert for known list/array
        // receivers (a single index). Maps are excluded — their keys are used verbatim — as are
        // unresolved receivers, to avoid corrupting non-list indexing.
        val simple = resolvedVarType?.substringAfterLast('.')?.substringBefore('<')?.trimEnd('?')?.trim()
        // Kotlin `String[i]` (CharSequence.get) — lua strings are NOT indexable tables; a
        // table-index on a string is silently nil (pocket2 #64: generateId built "nil"×16,
        // every timer shared ONE name and each CreateTimer clobbered the previous — the
        // whole game's timing collapsed). One char = one-char string in lua. The helper
        // evaluates the index ONCE - inlining it into both string.sub bounds re-ran a
        // side-effecting index (`s[random()]` returned multi-char runs, #110).
        if ((simple == "String" || simple == "CharSequence") && e.indexExpressions.size == 1) {
            return "ktox_charAt($arr, $indexText)"
        }
        if (simple in LIST_INDEX_TYPES && e.indexExpressions.size == 1) {
            return "${parenthesizeIndexTarget(arr)}[($indexText) + 1]"
        }
        // A map READ whose KEY compares structurally: the raw bracket read is identity, so
        // `mapOf(P(1) to "x")[P(1)]` answered nil for a key the map holds. Reads only — an
        // indexed WRITE routes through ktox_put at its assignment sites.
        if (!isLhsOfAssignment && e.indexExpressions.size == 1) {
            keyComparerExpression(arrayExpr, fileTranspiler?.resolution)?.let { eq ->
                return "ktox_get(${parenthesizeIndexTarget(arr)}, $indexText, $eq)"
            }
        }
        return "${parenthesizeIndexTarget(arr)}[$indexText]"
    }

    /**
     * Transpiles a block expression as an expression (e.g., inside another expression).
     * Example: `run { foo(); 42 }` -> `(function() foo(); return 42 end)()`
     */
    override fun transpileBlockExpression(
        e: KtBlockExpression,
        context: TranspilerContext,
    ): String {
        val statements = e.statements
        if (statements.size == 1) return transpileExpression(statements[0], context)
        val tmp = LuaWriter()
        val inner = makeInner(tmp)
        // #142: context-routed statements must follow the body into the inner writer.
        inner.transpile(e, context.makeInner(tmp, inner))
        return "(function()\n${tmp.toString().trimEnd()}\nend)()"
    }

    /**
     * Transpiles an `is` check expression.
     *
     * For Kotlin primitive types (String, Int, Boolean, etc.) the check is lowered to a
     * Lua `type()` comparison.  For user-defined class types the check delegates to the
     * `ktox_isinstance(obj, Class)` runtime helper (defined in ktox-lib.lua) which walks
     * the metatable chain, enabling correct `is` results for inheritance hierarchies.
     *
     * Examples:
     *   `x is String`  -> `type(x) == "string"`
     *   `x !is Int`    -> `not (type(x) == "number")`
     *   `x is MyClass` -> `ktox_isinstance(x, MyClass)`
     */
    override fun transpileIs(
        e: KtIsExpression,
        context: TranspilerContext,
    ): String {
        val operand = transpileExpression(e.leftHandSide, context)
        // Against a reified T (core's REIFIED_TYPE_CHECK): the function's hidden descriptor parameter. Against a value
        // class (core's VALUE_CLASS_KIND): its underlying value's kind.
        val check =
            e.getUserData(KtoxLoweringPass.REIFIED_TYPE_CHECK)?.let { "ktox_isinstance_of($operand, $it)" }
                ?: e.getUserData(KtoxLoweringPass.VALUE_CLASS_KIND)?.let { "ktox_isKind($operand, \"$it\")" }
                ?: e.getUserData(KtoxLoweringPass.STDLIB_EXCEPTION_CHECK)?.let { "ktox_isException($operand, \"$it\")" }
                ?: e.getUserData(KtoxLoweringPass.STANDARD_INTERFACE_CHECK)?.let { "ktox_isStandard($operand, \"$it\")" }
                ?: e.getUserData(KtoxLoweringPass.NATIVE_CLASS_CHECK)?.let { "ktox_isNative($operand, \"$it\")" }
                ?: "($operand ~= nil)".takeIf { e.getUserData(KtoxLoweringPass.NON_NULL_CHECK) == true }
                ?: enumCheck(operand, e)
                ?: luaIsCheck(operand, e.typeReference?.text ?: "?", e.getUserData(KtoxLoweringPass.ENUM_IMPLEMENTORS).orEmpty())
        return if (e.isNegated) "not ($check)" else check
    }

    /** The check against an ENUM core stamped on [check] ([KtoxLoweringPass.ENUM_TYPE_CHECK]): the value is one of its entries. */
    fun enumCheck(
        operand: String,
        check: org.jetbrains.kotlin.com.intellij.psi.PsiElement,
    ): String? = check.getUserData(KtoxLoweringPass.ENUM_TYPE_CHECK)?.let { "ktox_isinstance($operand, $it)" }

    /**
     * The lua runtime check proving `operand is <rawTypeName>` — ONE implementation for both
     * `is` expressions and `when` is-branches (the when path previously emitted a silent
     * always-true stub for non-primitive targets, #132).
     */
    fun luaIsCheck(
        operand: String,
        rawTypeName: String,
        // The enums whose entries are values of the type as well (core's ENUM_IMPLEMENTORS), which the check names.
        enums: List<String> = emptyList(),
    ): String {
        // Generic arguments never survive into lua — `x is List<*>` emitted `List<*>` VERBATIM
        // (a syntax error; KTOX-ISSUES #23). Strip them; stdlib containers are plain tables.
        val typeName = rawTypeName.substringBefore('<').trimEnd('?').trim()
        val luaType = KOTLIN_TYPE_TO_LUA_TYPE[typeName]
        return when {
            // An integral type is a WHOLE number: `2.5 is Int` answered true on the runtime kind alone. (A whole
            // Double still passes - one number type; documented.)
            typeName in INTEGRAL_IS_TYPES -> integralCheck(operand)
            // A Char is a one-character string here: `x is Char` asked the metatable chain of a `Char` no module
            // declares, and answered false for every Char.
            typeName == "Char" -> "ktox_isChar($operand)"
            luaType != null -> "type($operand) == \"$luaType\""
            // The standard library's containers by their runtime shapes: an ordered map carries its key sidecar, a
            // Pair and a Triple their own metatables, and an array is a list, or the set a set's function marked it
            // as. `type(x) == "table"` answered true for every one of them and for any class instance.
            typeName in LUA_MAP_TYPES -> "ktox_isMapValue($operand)"
            typeName == "Pair" -> "ktox_isPairValue($operand)"
            typeName == "Triple" -> "ktox_isTripleValue($operand)"
            KotlinMetadata.CONTAINER_RUNTIME_KINDS[typeName] == "list" -> "ktox_isKind($operand, \"list\")"
            KotlinMetadata.CONTAINER_RUNTIME_KINDS[typeName] == "set" -> "ktox_isKind($operand, \"set\")"
            typeName in KotlinMetadata.STDLIB_DISPATCH_TYPES -> "ktox_isListValue($operand)"
            // A VALUE CLASS erases to its underlying value, so `is` discriminates by the
            // UNDERLYING runtime type — the sealed-union pattern (`Item("item") | Number(n)`
            // serializing as "item" | number with exhaustive when). ktox_isinstance would
            // walk a metatable that raw strings/numbers never have.
            valueClassUnderlyingLuaType(typeName) != null ->
                "type($operand) == \"${valueClassUnderlyingLuaType(typeName)}\""
            // User-defined type: use metatable chain check from ktox-lib.lua
            else -> "ktox_isinstance($operand, $typeName${enums.joinToString("") { ", $it" }})"
        }
    }

    /** `x is Int`: a number, and a whole one; an operand that is not a plain name is bound once. */
    private fun integralCheck(operand: String): String =
        if (Regex("[A-Za-z_][A-Za-z0-9_.]*").matches(operand)) {
            "(type($operand) == \"number\" and $operand == math.floor($operand))"
        } else {
            "(function(__v) return type(__v) == \"number\" and __v == math.floor(__v) end)($operand)"
        }

    /**
     * Transpiles a collection literal expression.
     * Example: `[...]` (used in annotations) -> `{...}`
     */
    override fun transpileCollectionLiteral(
        e: KtCollectionLiteralExpression,
        context: TranspilerContext,
    ): String {
        val items = e.getInnerExpressions().joinToString(", ") { transpileExpression(it, context) }
        return "{$items}"
    }

    private fun doTranspileLocalProperty(
        prop: KtProperty,
        context: TranspilerContext,
    ) {
        val name = prop.name ?: return
        val init = prop.initializer

        // Desugar null-safe chains into a do...end block.
        if (init != null) {
            val chain = init.extractNullSafeChain()
            if (chain != null) {
                writer.line("local $name")
                emitNullSafeBlock(chain, context) { finalVar ->
                    val elvisDefault = chain.elvisDefault
                    if (elvisDefault != null) {
                        writer.beginBlock("if $finalVar ~= nil then")
                        writer.line("$name = $finalVar")
                        writer.dedent()
                        writer.line("else")
                        writer.indent()
                        // `x?.y ?: return` — a jump elvisDefault is a statement, not a value: emit the
                        // jump itself, not `name = <jump>` (invalid Lua).
                        if (elvisDefault.isJumpExpression()) {
                            transpile(elvisDefault, context)
                        } else {
                            writer.line("$name = ${transpileExpression(elvisDefault, context)}")
                        }
                        writer.endBlock()
                    } else {
                        writer.line("$name = $finalVar")
                    }
                }
                return
            }
        }

        // `val x = lhs ?: <jump>` (elvis with a return/throw/break/continue RHS): the RHS is a
        // statement, not a value, so bind the value and guard with the jump rather than emitting
        // `local x = ktox_elvis(lhs, <jump>)`, which is invalid Lua.
        init?.asElvisWithJump()?.let { (lhs, jump) ->
            writer.line("local $name = ${transpileExpression(lhs, context)}")
            writer.beginBlock("if $name == nil then")
            transpile(jump, context)
            writer.endBlock()
            return
        }

        val delegate = prop.delegate
        // `val x by lazy { expr }` → emit a proper lazy closure
        if (delegate != null) {
            val lazyLambda = extractLazyLambda(delegate.expression)
            if (lazyLambda != null) {
                val lazyBody = lazyLambda.bodyExpression
                // Emit: local __x_value, __x_init; local function x() ... end
                writer.line("local __${name}_value = nil")
                writer.line("local __${name}_init = false")
                writer.beginBlock("local function $name()")
                writer.beginBlock("if not __${name}_init then")
                if (lazyBody != null) {
                    val stmts = lazyBody.statements
                    if (stmts.size == 1) {
                        writer.line("__${name}_value = ${transpileExpression(stmts[0], context)}")
                    } else {
                        transpileBlock(lazyBody, context)
                    }
                }
                writer.line("__${name}_init = true")
                writer.endBlock()
                writer.line("return __${name}_value")
                writer.endBlock()
                return
            }
            // Unknown delegate: evaluate the delegate expression directly
            writer.line("local $name = ${transpileExpression(delegate.expression, context)}")
            return
        }

        val value = if (init != null) transpileExpression(init, context) else "nil"
        writer.line("local $name = $value")
    }

    /**
     * Transpiles a value-producing expression as an implicit return in Lua.
     * Handles null-safe chains by emitting a `do...end` block with `return` at each exit,
     * or simply emits `return <expr>` for regular expressions.
     */
    override fun transpileImplicitReturnValueExpression(
        expression: KtExpression,
        context: TranspilerContext,
    ) {
        // Null-safe chain → desugar into do…end block, with `return` at each exit.
        val chain = expression.extractNullSafeChain()
        if (chain != null) {
            emitNullSafeBlock(chain, context) { finalVar ->
                val elvisDefault = chain.elvisDefault
                if (elvisDefault != null) {
                    writer.beginBlock("if $finalVar ~= nil then")
                    writer.line("return $finalVar")
                    writer.dedent()
                    writer.line("else")
                    writer.indent()
                    // A jump elvisDefault (`return x?.y ?: return`) is already a statement — emit it
                    // directly rather than wrapping in another `return`.
                    if (elvisDefault.isJumpExpression()) {
                        transpile(elvisDefault, context)
                    } else {
                        writer.line("return ${transpileExpression(elvisDefault, context)}")
                    }
                    writer.endBlock()
                } else {
                    writer.line("return $finalVar")
                }
            }
            return
        }

        // Regular value-producing expression.
        writer.line("return ${transpileExpression(expression, context)}")
    }

    /**
     * Transpiles a destructuring declaration statement.
     *
     * `val (a, b, c) = expr` is lowered to individual `local` assignments:
     * ```lua
     * local __destr = expr
     * local a = __destr[1]
     * local b = __destr[2]
     * local c = __destr[3]
     * ```
     *
     * This uses 1-based numeric indexing, consistent with how `Pair.first` / `Pair.second`
     * are already transpiled (`[1]` / `[2]`).  Data-class `componentN()` accessors follow
     * the same pattern.  Entries whose name is `_` (the Kotlin discard placeholder) are
     * emitted as `local _ = ...` which is valid Lua and simply discards the value.
     */
    override fun transpileDestructuringDeclaration(
        declaration: KtDestructuringDeclaration,
        context: TranspilerContext,
    ) {
        val entries = declaration.entries
        val init = declaration.initializer
        if (entries.isEmpty()) return

        val initLua = if (init != null) transpileExpression(init, context) else "nil"
        // A LIST (core's DESTRUCTURED_LIST) is read through Kotlin's List.get: its element, unboxed, and
        // IndexOutOfBoundsException for one it does not have.
        val list = declaration.getUserData(com.isycat.ktox.core.KtoxLoweringPass.DESTRUCTURED_LIST) == true
        if (entries.size == 1) {
            // Single entry: no temp variable needed; the initializer is accessed once. It is the value's FIRST
            // component, not the value: `val (first) = listOf(9, 8)` bound the whole list.
            val name = entries[0].name ?: "_"
            writer.line(if (list) "local $name = ktox_get_index($initLua, 0)" else "local $name = ($initLua)[1]")
        } else {
            // Multiple entries: store in a temp so the initializer is evaluated only once.
            // The `__ktox_d` prefix is unlikely to collide with user-defined identifiers
            // (it uses the internal `ktox` namespace).
            val tempVar = "__ktox_d"
            writer.line("local $tempVar = $initLua")
            for ((index, entry) in entries.withIndex()) {
                val name = entry.name ?: "_"
                writer.line(if (list) "local $name = ktox_get_index($tempVar, $index)" else "local $name = $tempVar[${index + 1}]")
            }
        }
    }

    /**
     * Create a new [LuaExpressionTranspiler] for a nested body (lambda / `with` block / etc.)
     * that writes to [writer] but inherits all other configuration from this instance.
     */
    /**
     * Whether [receiver]'s TYPE is an object singleton — the dot-dispatch test asked of the type
     * rather than the spelling.
     *
     * `this` inside `fun Timers.repeating(…)` renders as `self`, a name in no set, so a member call
     * on it took the colon form and handed the object itself to the member's first parameter.
     */
    private fun receiverTypeIsStaticObject(receiver: KtExpression?): Boolean {
        val declared =
            if (receiver is KtThisExpression) {
                PsiTreeUtil
                    .getParentOfType(receiver, KtNamedFunction::class.java, true)
                    ?.receiverTypeReference
                    ?.text
            } else {
                getReceiverFqn(receiver)
            }
        return declared?.trimEnd('?')?.substringBefore('<')?.substringAfterLast('.')?.trim() in staticObjectTypes
    }

    override fun makeInner(writer: BaseTranspilerWriter): LuaExpressionTranspiler =
        LuaExpressionTranspiler(
            writer,
            ownerClass,
            replacements,
            primitiveExtensionFunctions,
            staticReceivers,
            staticObjectTypes,
            extensionProperties,
            classExtensionProperties,
            stdlibCallMappings,
            stdlibReceiverMappings,
            allFiles,
            fileTranspiler,
            stdlibValueMappings = stdlibValueMappings,
        )

    /**
     * If [expression] is a `lazy { ... }` call, returns the inner lambda expression.
     * Returns `null` for any other expression.
     */
    private fun extractLazyLambda(expression: KtExpression?): KtLambdaExpression? {
        if (expression !is KtCallExpression) return null
        val callee = expression.calleeExpression as? KtNameReferenceExpression ?: return null
        if (callee.getReferencedName() != "lazy") return null
        return expression.lambdaArguments.firstOrNull()?.getLambdaExpression()
            ?: expression.valueArguments.firstOrNull()?.getArgumentExpression() as? KtLambdaExpression
    }
}
