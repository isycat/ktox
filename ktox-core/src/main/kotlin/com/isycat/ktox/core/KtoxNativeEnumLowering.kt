package com.isycat.ktox.core

import org.jetbrains.kotlin.com.intellij.psi.PsiElement
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtPsiFactory
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtSafeQualifiedExpression
import org.jetbrains.kotlin.psi.KtStringTemplateEntryWithExpression
import org.jetbrains.kotlin.psi.KtStringTemplateExpression

/**
 * Lowers what a NATIVE enum's value cannot know about itself.
 *
 * A native enum's entries ARE values of the host — a number, in every enum the dota bindings declare — so the emitted
 * code holds `2` where Kotlin holds `DOTATeam.GOODGUYS`. Everything the Kotlin enum answers from its DECLARATION was
 * therefore dead or wrong in the emitted code, silently: `"" + team` and `team.toString()` printed the number, `.name`
 * and `.ordinal` read a member of a number (nil in lua, undefined in JS), `compareTo` answered NaN, and `entries`,
 * `values()` and `valueOf` read a table no VM defines.
 *
 * Core has the declaration ([nativeEnumOf] reads the entries, their native names and their numbers off the classpath),
 * so each of these lowers here to the Kotlin a person would write by hand: a `when` over the entries, a `listOf` of
 * them, a `map` before a join. Every target renders that with the `when`, the comparisons and the string handling it
 * already has, and native enums reach no language module.
 *
 * Refused, loudly, rather than answered with a guess:
 *  - an entry's identity (`name`, `ordinal`, `toString`, an order comparison) on an enum whose entries SHARE a value —
 *    the engine's own aliases, where `DOTA_TEAM_FIRST` IS `DOTA_TEAM_GOODGUYS`: the value does not say which entry it
 *    came from;
 *  - the standard library's ordering (`sorted()`, `sortedBy { it.team }`) on an enum whose values do not rise with its
 *    declaration order — Kotlin orders by `ordinal`, the values order by number, and the two disagree;
 *  - a string conversion of a value that HOLDS a native enum where this cannot rewrite the printing (a class of the
 *    program's own with such a property).
 */
internal class KtoxNativeEnumLowering(
    private val file: KtFile,
    private val factory: KtPsiFactory,
    /** The source declaration of the program enum of that fully-qualified name, where the program declares it. */
    private val programEnum: (String) -> org.jetbrains.kotlin.psi.KtClass? = { null },
    /** The `toString` a program enum declares for itself, or null. */
    private val ownToStringOf: (org.jetbrains.kotlin.psi.KtClass) -> org.jetbrains.kotlin.psi.KtNamedFunction? = { null },
    /** The name of the function that prints an entry of whichever enum of the program has it, written into the file when asked for. */
    private val erasedEnumString: () -> String? = { null },
) {
    private companion object {
        const val ENUM_NAME = "kotlin.Enum.name"
        const val ENUM_ORDINAL = "kotlin.Enum.ordinal"
        val TO_STRING = setOf("kotlin.Enum.toString", "kotlin.Any.toString")
        val COMPARE_TO = setOf("kotlin.Enum.compareTo", "kotlin.Comparable.compareTo")
        const val REIFIED_VALUES = "kotlin.enumValues"
        const val REIFIED_ENTRIES = "kotlin.enumEntries"
        const val REIFIED_VALUE_OF = "kotlin.enumValueOf"
        val PRINTERS = setOf("kotlin.io.println", "kotlin.io.print")
        val JOINS = setOf("kotlin.collections.joinToString", "kotlin.collections.joinTo")

        /** Collections Kotlin prints element by element, as `[a, b]`. */
        val LISTS =
            setOf(
                "kotlin.collections.List", "kotlin.collections.MutableList", "kotlin.collections.Collection",
                "kotlin.collections.MutableCollection", "kotlin.collections.Iterable", "kotlin.collections.MutableIterable",
                "kotlin.collections.Set", "kotlin.collections.MutableSet", "kotlin.collections.ArrayList",
                "kotlin.collections.ArrayDeque",
                "kotlin.collections.LinkedHashSet", "kotlin.collections.HashSet", "java.util.ArrayList",
                "java.util.LinkedHashSet", "java.util.HashSet",
            )

        /** Maps Kotlin prints entry by entry, as `{a=1}`. */
        val MAPS =
            setOf(
                "kotlin.collections.Map", "kotlin.collections.MutableMap", "kotlin.collections.LinkedHashMap",
                "kotlin.collections.HashMap", "java.util.LinkedHashMap", "java.util.HashMap",
            )

        const val PAIR = "kotlin.Pair"
        const val TRIPLE = "kotlin.Triple"

        /** Ordering that compares the values THEMSELVES — which, for an enum, Kotlin answers by `ordinal`. */
        val NATURAL_ORDER_OPS =
            setOf(
                "sorted", "sortedDescending", "sort", "sortDescending", "max", "min", "maxOrNull", "minOrNull",
                "coerceIn", "coerceAtLeast", "coerceAtMost", "compareValues", "naturalOrder", "reverseOrder",
            )

        /** Ordering that compares what a SELECTOR answers, which is only an enum's order when the selector answers one. */
        val SELECTOR_ORDER_OPS =
            setOf(
                "sortedBy", "sortedByDescending", "maxBy", "minBy", "maxByOrNull", "minByOrNull", "maxOf", "minOf",
                "maxOfOrNull", "minOfOrNull", "compareBy", "compareByDescending",
            )
    }

    /** The enums the text being built refers to, by the receiver name that stands for each. */
    private val pending = LinkedHashMap<String, NativeEnum>()

    /** The PROGRAM enum each `<subject>.name` this pass writes reads, by subject text — see [stampNameReads]. */
    private val pendingNames = LinkedHashMap<String, TypeShape>()

    /** The PROGRAM enum, and its own `toString`, each `<subject>.toString()` this pass writes calls — see [stampNameReads]. */
    private val pendingPrinters = LinkedHashMap<String, Pair<TypeShape, org.jetbrains.kotlin.psi.KtNamedFunction>>()

    /** On a qualified expression this pass wrote ([build]): a string form, converted once. */
    private val WRITTEN_FORM: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Boolean> =
        org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.nativeEnum.writtenForm")

    /** The FLOATING subjects this pass writes a conversion of, by subject text — see [stampNameReads]. */
    private val pendingFloats = LinkedHashMap<String, TypeShape>()

    /** The MAP ENTRY reads this pass writes, by read text, to the member each one answers — see [stampNameReads]. */
    private val pendingEntryMembers = LinkedHashMap<String, String>()

    /** The map VIEW reads this pass writes (`m.entries`), by read text, to the set type each one answers — see [stampNameReads]. */
    private val pendingSetViews = LinkedHashMap<String, String>()

    /** Keeps the lambda parameters of nested conversions apart. */
    private var lambdaCount = 0

    fun lower() {
        lowerEntryIdentity()
        lowerOrderComparisons()
        lowerDeclarationMembers()
        lowerStringConversions()
        lowerDataClassToString()
        rejectOrderingThatDisagrees()
    }

    /**
     * Writes the `toString` of a data class that holds a native enum, which its own would print as the engine's
     * number: `Pick(team=GOODGUYS)`, as Kotlin prints it, rather than `Pick(team=2)`.
     *
     * A data class's `toString` is the LANGUAGES' to generate, and each of them prints a field with the runtime's own
     * conversion — which for a native enum is the number it is. Declaring the function here is what a person would do
     * about it, and every target already leaves a declared `toString` alone.
     */
    private fun lowerDataClassToString() {
        for (cls in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtClass>()) {
            if (!cls.isData()) continue
            val declared = cls.body?.declarations?.filterIsInstance<org.jetbrains.kotlin.psi.KtNamedFunction>().orEmpty()
            if (declared.any { it.name == "toString" }) continue
            val components = cls.primaryConstructor?.valueParameters?.filter { it.hasValOrVar() }.orEmpty()
            if (components.isEmpty()) continue
            val shapes =
                components.map { parameter ->
                    parameter.typeReference?.let { KtoxAnalysis.typeShapeOfTypeReference(it) }
                }
            if (shapes.none { holdsWrittenForm(it) }) continue
            val fields =
                components.zip(shapes).joinToString(", ") { (parameter, shape) ->
                    val name = parameter.name ?: return@joinToString ""
                    "$name=\${" + stringFormText(name, shape, cls.primaryConstructor ?: cls) + "}"
                }
            val function = factory.createFunction("override fun toString(): String = \"${cls.name}($fields)\"")
            if (cls.body == null) {
                // `data class Pick(val team: EngineTeam)` has no body to declare anything in yet.
                val empty = factory.createClass("class __KtoxBody {\n}").body ?: continue
                cls.add(empty)
            }
            val body = cls.body ?: continue
            val anchor = body.rBrace
            val added =
                if (anchor != null) {
                    body.addBefore(function, anchor)
                } else {
                    body.add(function)
                } as org.jetbrains.kotlin.psi.KtNamedFunction
            // PSI's add inserts a COPY: the stamps go on what is now in the tree, not on what was handed over.
            added.putUserData(KtoxLoweringPass.SYNTHESIZED_DECLARATION, true)
            stampEntryReferences(added)
            stampNameReads(added)
            pending.clear()
            pendingNames.clear()
            pendingFloats.clear()
            pendingEntryMembers.clear()
            pendingSetViews.clear()
        }
    }

    // ── sites ────────────────────────────────────────────────────────────────────────────────────

    /** `name`, `ordinal`, `toString()` and `compareTo` on a native enum value. */
    private fun lowerEntryIdentity() {
        for (qualified in file.collectDescendantsOfType<KtQualifiedExpression>()) {
            if (!qualified.isValid) continue
            val receiver = qualified.receiverExpression
            val safe = qualified is KtSafeQualifiedExpression
            when (val selector = qualified.selectorExpression) {
                is KtNameReferenceExpression -> {
                    val member = KtoxAnalysis.resolvedCallableFqn(selector) ?: continue
                    if (member != ENUM_NAME && member != ENUM_ORDINAL) continue
                    val enum = nativeEnumOfExpression(receiver) ?: continue
                    val constant = constantEntryOf(receiver, enum)
                    val lowered =
                        when {
                            // A constant entry answers ITS own name and ordinal, whatever else shares its value.
                            constant != null && member == ENUM_NAME -> build("\"${constant.name}\"")
                            constant != null -> build(enum.entries.indexOf(constant).toString())
                            member == ENUM_NAME -> nameExpression(enum, receiver, nullBranch = if (safe) "null" else null)
                            else -> ordinalExpression(enum, receiver, nullBranch = if (safe) "null" else null)
                        }
                    if (constant == null) refuseAmbiguous(enum, qualified, "`.${selector.getReferencedName()}`")
                    // A safe read answers null where the receiver is null, and the emitters route a nullable operand
                    // differently (lua prints `null` through its own conversion rather than concatenating nil).
                    val answers = (if (member == ENUM_NAME) "kotlin.String" else "kotlin.Int") + if (safe) "?" else ""
                    replace(qualified, stampType(lowered, answers))
                }
                is KtCallExpression -> {
                    val callee = selector.calleeExpression as? KtNameReferenceExpression ?: continue
                    val member = KtoxAnalysis.resolvedCallableFqn(callee) ?: continue
                    if (member in TO_STRING && selector.valueArguments.isEmpty()) {
                        val enum = nativeEnumOfExpression(receiver) ?: continue
                        val constant = constantEntryOf(receiver, enum)
                        if (constant != null) {
                            replace(qualified, stampType(build("\"${constant.name}\""), "kotlin.String"))
                        } else {
                            refuseAmbiguous(enum, qualified, "`toString()`")
                            replace(qualified, nameExpression(enum, receiver, nullBranch = if (safe) "null" else null))
                        }
                    } else if (member in COMPARE_TO && selector.valueArguments.size == 1) {
                        val enum = nativeEnumOfExpression(receiver) ?: continue
                        val other = selector.valueArguments.single().getArgumentExpression() ?: continue
                        val left = constantEntryOf(receiver, enum)
                        val right = constantEntryOf(other, enum)
                        // Kotlin's `Enum.compareTo` is the DIFFERENCE of the ordinals, not its sign (`Enum.compareTo`
                        // on the JVM answers `ordinal - other.ordinal`), so the lowering subtracts.
                        if (left != null && right != null) {
                            val answer = enum.entries.indexOf(left) - enum.entries.indexOf(right)
                            replace(qualified, stampType(build(answer.toString()), "kotlin.Int"))
                            continue
                        }
                        refuseAmbiguous(enum, qualified, "`compareTo`")
                        val compared =
                            build(
                                "__ktox_v0 - __ktox_v1",
                                ordinalExpression(enum, receiver, null),
                                ordinalExpression(enum, other, null),
                            )
                        replace(qualified, stampType(compared, "kotlin.Int"))
                    }
                }
                else -> continue
            }
        }
    }

    /** `a < b` and friends on native enum values: Kotlin compares their ordinals. */
    private fun lowerOrderComparisons() {
        for (binary in file.collectDescendantsOfType<KtBinaryExpression>()) {
            if (!binary.isValid) continue
            val rendered =
                when (binary.operationReference.getReferencedNameElementType()) {
                    KtTokens.LT -> "<"
                    KtTokens.GT -> ">"
                    KtTokens.LTEQ -> "<="
                    KtTokens.GTEQ -> ">="
                    else -> continue
                }
            val left = binary.left ?: continue
            val right = binary.right ?: continue
            val enum = nativeEnumOfExpression(left) ?: continue
            if (nativeEnumOfExpression(right)?.fqn != enum.fqn) continue
            val leftConstant = constantEntryOf(left, enum)
            val rightConstant = constantEntryOf(right, enum)
            if (leftConstant != null && rightConstant != null) {
                val a = enum.entries.indexOf(leftConstant)
                val b = enum.entries.indexOf(rightConstant)
                val answer =
                    when (rendered) {
                        "<" -> a < b
                        ">" -> a > b
                        "<=" -> a <= b
                        else -> a >= b
                    }
                replace(binary, stampType(build(answer.toString()), "kotlin.Boolean"))
                continue
            }
            refuseAmbiguous(enum, binary, "an order comparison")
            val compared =
                build(
                    "__ktox_v0 $rendered __ktox_v1",
                    ordinalExpression(enum, left, null),
                    ordinalExpression(enum, right, null),
                )
            replace(binary, stampType(compared, "kotlin.Boolean"))
        }
    }

    /** `E.entries`, `E.values()`, `E.valueOf(s)`, and the reified `enumValues`/`enumEntries`/`enumValueOf`. */
    private fun lowerDeclarationMembers() {
        for (qualified in file.collectDescendantsOfType<KtDotQualifiedExpression>()) {
            if (!qualified.isValid) continue
            val selector = qualified.selectorExpression
            val call = selector as? KtCallExpression
            val reference =
                (call?.calleeExpression ?: selector) as? KtNameReferenceExpression ?: continue
            val member = KtoxAnalysis.resolvedCallableFqn(reference) ?: continue
            val enum = nativeEnumOf(member.substringBeforeLast('.')) ?: continue
            when (reference.getReferencedName()) {
                "entries" ->
                    if (call == null) {
                        replace(qualified, stampType(build(entryListText(enum, array = false)), "kotlin.collections.List"))
                    }
                "values" ->
                    if (call != null && call.valueArguments.isEmpty()) {
                        replace(qualified, stampType(build(entryListText(enum, array = true)), "kotlin.Array"))
                    }
                "valueOf" -> {
                    val argument = call?.valueArguments?.singleOrNull()?.getArgumentExpression() ?: continue
                    val copy = argument.copy() as KtExpression
                    replace(qualified, stampType(build(valueOfText(enum), argument, copy), enum.fqn))
                }
                else -> continue
            }
        }
        for (call in file.collectDescendantsOfType<KtCallExpression>()) {
            if (!call.isValid) continue
            if ((call.parent as? KtQualifiedExpression)?.selectorExpression === call) continue
            val callee = call.calleeExpression as? KtNameReferenceExpression ?: continue
            val member = KtoxAnalysis.resolvedCallableFqn(callee) ?: continue
            if (member != REIFIED_VALUES && member != REIFIED_ENTRIES && member != REIFIED_VALUE_OF) continue
            val enum = KtoxAnalysis.reifiedTypeArgumentFqn(call)?.let { nativeEnumOf(it) } ?: continue
            if (member == REIFIED_VALUE_OF) {
                val argument = call.valueArguments.singleOrNull()?.getArgumentExpression() ?: continue
                replace(call, stampType(build(valueOfText(enum), argument, argument.copy() as KtExpression), enum.fqn))
            } else {
                val list = build(entryListText(enum, array = member == REIFIED_VALUES))
                replace(call, stampType(list, if (member == REIFIED_VALUES) "kotlin.Array" else "kotlin.collections.List"))
            }
        }
    }

    /** Every place a value becomes a string, where the value holds a native enum. */
    private fun lowerStringConversions() {
        // `"$team"`, `"${teams}"`
        for (entry in file.collectDescendantsOfType<KtStringTemplateEntryWithExpression>()) {
            if (!entry.isValid) continue
            val expression = entry.expression ?: continue
            val text = stringFormTextOf(expression, "__ktox_v0") ?: continue
            val marker = factory.createExpression("__ktox_slot")
            val expressionNode = expression.node
            expressionNode.treeParent.replaceChild(expressionNode, marker.node)
            val template = build("\"\${$text}\"", expression) as KtStringTemplateExpression
            val entryNode = entry.node
            entryNode.treeParent.replaceChild(entryNode, template.entries.single().node)
        }
        // `"x" + team` — and every String `+` right operand.
        for (binary in file.collectDescendantsOfType<KtBinaryExpression>()) {
            if (!binary.isValid) continue
            if (binary.operationReference.getReferencedNameElementType() != KtTokens.PLUS) continue
            val left = binary.left ?: continue
            val right = binary.right ?: continue
            if (KtoxAnalysis.typeFqnOf(left)?.removeSuffix("?") != "kotlin.String") continue
            val text = stringFormTextOf(right, "__ktox_v0") ?: continue
            rewriteInPlace(right, text)
        }
        // `pairOfTeams.toString()` — a value that HOLDS native enums (a native enum's own toString is handled above).
        for (qualified in file.collectDescendantsOfType<KtQualifiedExpression>()) {
            if (!qualified.isValid) continue
            val call = qualified.selectorExpression as? KtCallExpression ?: continue
            if (call.valueArguments.isNotEmpty()) continue
            val callee = call.calleeExpression as? KtNameReferenceExpression ?: continue
            // Any `toString()`: a type that overrides it (Pair, a collection) declares its own, and every one of them
            // prints what it holds — which is the conversion this rewrites.
            if (callee.getReferencedName() != "toString") continue
            if (qualified.getUserData(WRITTEN_FORM) == true) continue
            val receiver = qualified.receiverExpression
            if (nativeEnumOfExpression(receiver) != null) continue
            val text = stringFormTextOf(receiver, "__ktox_v0") ?: continue
            replace(qualified, build(text, receiver))
        }
        // `println(team)`, `sb.append(team)`
        for (call in file.collectDescendantsOfType<KtCallExpression>()) {
            if (!call.isValid) continue
            val callee = call.calleeExpression as? KtNameReferenceExpression ?: continue
            val member = KtoxAnalysis.resolvedCallableFqn(callee) ?: continue
            val appends = member.substringAfterLast('.').let { it == "append" || it == "appendLine" } && "StringBuilder" in member
            if (member !in PRINTERS && !appends) continue
            val argument = call.valueArguments.singleOrNull()?.getArgumentExpression() ?: continue
            val text = stringFormTextOf(argument, "__ktox_v0") ?: continue
            rewriteInPlace(argument, text)
        }
        // `teams.joinToString()` with no transform prints each element with `toString()`: map them first.
        for (call in file.collectDescendantsOfType<KtCallExpression>()) {
            if (!call.isValid) continue
            val callee = call.calleeExpression as? KtNameReferenceExpression ?: continue
            if (KtoxAnalysis.resolvedCallableFqn(callee) !in JOINS) continue
            if (call.lambdaArguments.isNotEmpty()) continue
            if (call.valueArguments.any { it.getArgumentName()?.asName?.asString() == "transform" }) continue
            val receiver = (call.parent as? KtQualifiedExpression)?.receiverExpression ?: continue
            val element = KtoxAnalysis.typeShapeOf(receiver)?.arguments?.firstOrNull() ?: continue
            if (!holdsWrittenForm(element)) continue
            val parameter = "__ktox_e${lambdaCount++}"
            val elementText = stringFormText(parameter, element, receiver)
            rewriteInPlace(receiver, "__ktox_v0.map { $parameter -> $elementText }")
        }
    }

    /**
     * Refuses the standard library's ordering where Kotlin's order and the host's values disagree.
     *
     * Kotlin orders an enum by its ENTRIES (`ordinal`), and the values the target holds order by NUMBER. For most
     * engine enums those are the same order; for one whose numbers do not rise with its declaration, or that gives two
     * entries one number, they are not, and a sort would silently answer a different order than Kotlin's.
     *
     * Only where an enum VALUE is what gets compared:
     *  - a natural-order op compares the elements themselves (`teams.sorted()`, `team.coerceIn(a, b)`);
     *  - a selector op compares what the selector answers (`picks.sortedBy { it.team }` does, `sortedBy { it.ordinal }`
     *    does not — that compares the Int this lowering writes, which is exactly Kotlin's order);
     *  - a comparator op (`sortedWith`) compares by the comparator's own body, whose `<` and `compareTo` are lowered
     *    where they are written, so there is nothing left to refuse.
     */
    private fun rejectOrderingThatDisagrees() {
        for (call in file.collectDescendantsOfType<KtCallExpression>()) {
            if (!call.isValid) continue
            val callee = call.calleeExpression as? KtNameReferenceExpression ?: continue
            val name = callee.getReferencedName()
            if (name !in NATURAL_ORDER_OPS && name !in SELECTOR_ORDER_OPS) continue
            val member = KtoxAnalysis.resolvedCallableFqn(callee) ?: continue
            if (ORDERING_PACKAGES.none { member.startsWith(it) }) continue
            val compared = if (name in NATURAL_ORDER_OPS) naturalOrderComparands(call) else selectorAnswers(call)
            for (shape in compared) {
                val enum = nativeEnumOf(shape.fqn) ?: continue
                if (enum.aliases.isEmpty() && enum.orderMatchesDeclaration) continue
                throw KtoxUnsupportedException(
                    "ktox: `$name` puts ${enum.simpleName} values in Kotlin's order, which the emitted code cannot: " +
                        "Kotlin orders an enum by its entries, and the values the target holds order by number, which " +
                        "for ${enum.simpleName} is a different order (${KtoxUnsupportedException.locationOf(call)}). " +
                        "Order by what you mean, for instance `sortedBy { it.ordinal }`.",
                )
            }
        }
    }

    /** What a natural-order op compares: the receiver, its elements, the arguments, and any reified type argument. */
    private fun naturalOrderComparands(call: KtCallExpression): List<TypeShape> =
        buildList {
            (call.parent as? KtQualifiedExpression)?.receiverExpression?.let { receiver ->
                KtoxAnalysis.typeShapeOf(receiver)?.let { shape ->
                    add(shape)
                    addAll(shape.arguments.filterNotNull())
                }
            }
            for (argument in call.valueArguments) {
                argument.getArgumentExpression()?.let { expression ->
                    KtoxAnalysis.typeShapeOf(expression)?.let(::add)
                }
            }
            KtoxAnalysis.reifiedTypeArgumentFqn(call)?.let { add(TypeShape(it, nullable = false)) }
        }

    /** What a selector op compares: what each selector lambda answers, and nothing about the receiver. */
    private fun selectorAnswers(call: KtCallExpression): List<TypeShape> =
        buildList {
            val lambdas =
                call.lambdaArguments.mapNotNull { it.getLambdaExpression() } +
                    call.valueArguments.mapNotNull { it.getArgumentExpression() as? org.jetbrains.kotlin.psi.KtLambdaExpression }
            for (lambda in lambdas) {
                val answer = lambda.bodyExpression?.statements?.lastOrNull() ?: continue
                KtoxAnalysis.typeShapeOf(answer)?.let(::add)
            }
        }

    // ── the Kotlin this writes ───────────────────────────────────────────────────────────────────

    /** The name `when` over [expr], stamped String so every emitter routes its result as one. */
    private fun nameExpression(
        enum: NativeEnum,
        expr: KtExpression,
        nullBranch: String?,
    ): KtExpression =
        stampType(
            build(nameText(enum, "__ktox_v0", nullBranch), expr),
            if (nullBranch == "null") "kotlin.String?" else "kotlin.String",
        )

    /** The ordinal `when` over [expr], stamped Int: lua routes `compareTo` and `<` by the operand's type. */
    private fun ordinalExpression(
        enum: NativeEnum,
        expr: KtExpression,
        nullBranch: String?,
    ): KtExpression =
        stampType(
            build(ordinalText(enum, "__ktox_v0", nullBranch), expr),
            if (nullBranch == "null") "kotlin.Int?" else "kotlin.Int",
        )

    /**
     * Stamps [expression] with the type it answers ([KtoxAnalysis.SYNTHESIZED_TYPE]). The frontend never saw this
     * node, and an emitter that routes by type — lua's `compareTo` (a string comparer or a number one), a
     * concatenation's operator — has nothing else to go on.
     */
    private fun stampType(
        expression: KtExpression,
        fqn: String,
    ): KtExpression = expression.apply { putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, fqn) }

    /** `when (subject) { <entry> -> "NAME"; … }`. */
    private fun nameText(
        enum: NativeEnum,
        subjectText: String,
        nullBranch: String?,
    ): String = entryWhenText(enum, subjectText, nullBranch) { "\"${it.name}\"" }

    /** `when (subject) { <entry> -> 0; … }`. */
    private fun ordinalText(
        enum: NativeEnum,
        subjectText: String,
        nullBranch: String?,
    ): String = entryWhenText(enum, subjectText, nullBranch) { enum.entries.indexOf(it).toString() }

    private fun entryWhenText(
        enum: NativeEnum,
        subjectText: String,
        nullBranch: String?,
        answer: (NativeEnumEntry) -> String,
    ): String {
        val receiver = receiverFor(enum)
        val branches =
            buildString {
                if (nullBranch != null) append("\n    null -> $nullBranch")
                // One branch per VALUE: an entry that shares its value with the entry a value answers as would
                // never be reached, and its name is not what the value means.
                for (entry in enum.entries) {
                    if (enum.canonicalOf(entry) !== entry) continue
                    append("\n    $receiver.${entry.name} -> ${answer(entry)}")
                }
            }
        return "when ($subjectText) {$branches\n    else -> throw IllegalStateException(" +
            "\"no ${enum.simpleName} entry has this value\")\n}"
    }

    /** `listOf(<entry>, …)` or `arrayOf(<entry>, …)`. */
    private fun entryListText(
        enum: NativeEnum,
        array: Boolean,
    ): String {
        val receiver = receiverFor(enum)
        return enum.entries.joinToString(", ", if (array) "arrayOf(" else "listOf(", ")") { "$receiver.${it.name}" }
    }

    /** `when (name) { "A" -> <entry>; …; else -> throw IllegalArgumentException(…) }`, over `__ktox_v0`/`__ktox_v1`. */
    private fun valueOfText(enum: NativeEnum): String {
        val receiver = receiverFor(enum)
        val branches = enum.entries.joinToString("") { "\n    \"${it.name}\" -> $receiver.${it.name}" }
        return "when (__ktox_v0) {$branches\n    else -> throw IllegalArgumentException(" +
            "\"No enum constant ${enum.fqn}.\" + __ktox_v1)\n}"
    }

    /**
     * How [expr] becomes a string, as Kotlin prints it, with [subjectText] standing for the value — or null when its
     * type holds no native enum and there is nothing to rewrite.
     */
    private fun stringFormTextOf(
        expr: KtExpression,
        subjectText: String,
    ): String? {
        // An entry typed as no enum in particular: through a reified parameter the enum is the parameter's descriptor,
        // and through anything else it is whichever enum of the program has the value.
        KtoxAnalysis.erasedEnumOf(expr)?.let { erased ->
            val nullable = KtoxAnalysis.typeFqnOf(expr)?.endsWith("?") == true
            if (erased.isNotEmpty()) {
                pendingNames[subjectText] = TypeShape(erased, nullable = nullable, isEnum = true)
                return if (nullable) "($subjectText?.name ?: \"null\")" else "$subjectText.name"
            }
            val printer = erasedEnumString() ?: return null
            return if (nullable) "($subjectText?.let { __ktox_entry -> $printer(__ktox_entry) } ?: \"null\")" else "$printer($subjectText)"
        }
        val shape = KtoxAnalysis.typeShapeOf(expr) ?: return null
        if (!holdsAnEnum(shape)) return null
        return stringFormText(subjectText, shape, expr)
    }

    /**
     * Whether [shape] is an enum, or holds one — a NATIVE enum, whose value is the host's, or a PROGRAM's own, whose
     * value is whatever the target holds for the entry (its `@NativeName`, where it has one). Kotlin prints both by
     * the ENTRY's name, so both are this pass's business.
     */
    private fun holdsAnEnum(shape: TypeShape?): Boolean =
        shape != null &&
            (holdsNativeEnum(shape) || isProgramEnum(shape) || shape.arguments.any { holdsWrittenForm(it) })

    /**
     * Whether [shape] is a value this pass must write the printing of when it is NESTED in something printed: an
     * enum, or a floating value. A BARE floating value is not this pass's - the conversion sites stamp those
     * directly ([KtoxLoweringPass.FLOATING_STRING_FORM]) - but one inside a list, a map, a pair or a data class is,
     * because there the conversion happens in the runtime's own printer, which has no type to decide by.
     */
    private fun holdsWrittenForm(shape: TypeShape?): Boolean =
        shape != null &&
            (holdsNativeEnum(shape) || isProgramEnum(shape) || isFloating(shape) || shape.arguments.any { holdsWrittenForm(it) })

    /**
     * Whether [shape] is a Double or a Float. Kotlin writes a whole-valued one WITH its fraction ("1.0"), and a
     * target's own printer writes "1" - inside a collection that is the runtime's list printer, which has no type to
     * decide by, so the conversion is written out here instead.
     */
    private fun isFloating(shape: TypeShape?): Boolean = shape?.fqn == "kotlin.Double" || shape?.fqn == "kotlin.Float"

    /**
     * The `toString` the program enum [shape] names declares for itself, or null when it declares none (or is not in
     * the sources: a library's prints by its entry's name here).
     */
    private fun ownToStringOf(shape: TypeShape): org.jetbrains.kotlin.psi.KtNamedFunction? {
        val enum = programEnum(shape.fqn) ?: return null
        if (!enum.isEnum()) return null
        return ownToStringOf(enum)
    }

    /** Whether [shape] is an enum the PROGRAM declares rather than the host — the ones [nativeEnumOf] does not claim. */
    private fun isProgramEnum(shape: TypeShape?): Boolean =
        shape != null && shape.isEnum && nativeEnumOf(shape.fqn) == null

    /**
     * The Kotlin that prints [shape]'s value, read through [subjectText], the way Kotlin prints it: a native enum by
     * its entry's name, a collection element by element, a map entry by entry, a pair or triple field by field.
     * Refuses any other type that holds a native enum.
     */
    private fun stringFormText(
        subjectText: String,
        shape: TypeShape?,
        site: KtExpression,
    ): String {
        if (shape == null || !holdsWrittenForm(shape)) return "\"\${$subjectText}\""
        val enum = nativeEnumOf(shape.fqn)
        if (enum != null) {
            refuseAmbiguous(enum, site, "a string conversion")
            return nameText(enum, subjectText, nullBranch = if (shape.nullable) "\"null\"" else null)
        }
        // A PROGRAM's own enum: Kotlin prints the ENTRY's name, and `.name` is exactly that in every target - the
        // emitted enum already carries it. Writing the Kotlin a person would write keeps every language out of it.
        if (isProgramEnum(shape)) {
            // Its own `toString`, where the enum declares one: that is what Kotlin prints an entry with.
            val printer = ownToStringOf(shape)
            if (printer != null) {
                pendingPrinters[subjectText] = shape to printer
                return if (shape.nullable) "($subjectText?.toString() ?: \"null\")" else "$subjectText.toString()"
            }
            pendingNames[subjectText] = shape
            return if (shape.nullable) "($subjectText?.name ?: \"null\")" else "$subjectText.name"
        }
        if (isFloating(shape)) {
            // Written as a TEMPLATE, which is a string conversion like any other: the read inside it is marked
            // floating ([KtoxLoweringPass.FLOATING_STRING_FORM]) and each target then writes Kotlin's form of the
            // value. A null prints "null" there, as Kotlin prints it.
            pendingFloats[subjectText] = shape
            return "\"\${$subjectText}\""
        }
        val access = if (shape.nullable) "$subjectText?." else "$subjectText."
        val tail = if (shape.nullable) " ?: \"null\"" else ""
        val parameter = "__ktox_e${lambdaCount++}"
        return when {
            shape.fqn in LISTS -> {
                val element = stringFormText(parameter, shape.arguments.firstOrNull(), site)
                "(${access}joinToString(\", \", \"[\", \"]\") { $parameter -> $element }$tail)"
            }
            shape.fqn in MAPS -> {
                pendingEntryMembers["$parameter.key"] = "key"
                pendingEntryMembers["$parameter.value"] = "value"
                // The `entries` read is the SET Kotlin types it as, and says so: a target that walks a set and a list
                // differently (JS) read the frontend's silence on this written node as a list, and joined nothing.
                pendingSetViews["${access}entries"] = if (shape.nullable) "kotlin.collections.Set?" else "kotlin.collections.Set"
                val key = stringFormText("$parameter.key", shape.arguments.getOrNull(0), site)
                val value = stringFormText("$parameter.value", shape.arguments.getOrNull(1), site)
                "(${access}entries.joinToString(\", \", \"{\", \"}\") { $parameter -> \"\${$key}=\${$value}\" }$tail)"
            }
            shape.fqn == PAIR || shape.fqn == TRIPLE -> {
                val fields = if (shape.fqn == PAIR) listOf("first", "second") else listOf("first", "second", "third")
                val rendered =
                    fields.mapIndexed { index, field ->
                        "\${" + stringFormText("$parameter.$field", shape.arguments.getOrNull(index), site) + "}"
                    }
                "(${access}let { $parameter -> \"(${rendered.joinToString(", ")})\" }$tail)"
            }
            // A type ktox EMITS prints through its own `toString`, which this pass writes for a data class holding a
            // native enum ([lowerDataClassToString]) and which is otherwise the program's own: nothing to rewrite here.
            shape.sourceDeclared -> "\"\${$subjectText}\""
            // A CLASSPATH type's printing is not ktox's to change: a data class in a jar prints the field it holds,
            // which for a native enum is the engine's number where Kotlin prints the entry's name.
            else ->
                throw KtoxUnsupportedException(
                    "ktox: a string conversion of ${shape.fqn.substringAfterLast('.')} would print the engine's numbers " +
                        "for the ${nativeEnumsIn(shape).joinToString(", ") { it.simpleName }} it holds, where Kotlin " +
                        "prints their names, and ${shape.fqn.substringAfterLast('.')} is not a type ktox emits " +
                        "(${KtoxUnsupportedException.locationOf(site)}). Build the string from the parts you mean, " +
                        "with `.name` for each.",
                )
        }
    }

    // ── helpers ──────────────────────────────────────────────────────────────────────────────────

    private val ORDERING_PACKAGES = listOf("kotlin.collections.", "kotlin.comparisons.", "kotlin.ranges.", "kotlin.sequences.")

    private fun nativeEnumOfExpression(expr: KtExpression): NativeEnum? =
        KtoxAnalysis.typeShapeOf(expr)?.let { nativeEnumOf(it.fqn) }

    /** Whether [shape] is a native enum or holds one in a type argument. */
    private fun holdsNativeEnum(shape: TypeShape?): Boolean = nativeEnumsIn(shape).isNotEmpty()

    private fun nativeEnumsIn(shape: TypeShape?): List<NativeEnum> {
        if (shape == null) return emptyList()
        return listOfNotNull(nativeEnumOf(shape.fqn)) +
            shape.arguments.flatMap { nativeEnumsIn(it) } +
            classpathComponentEnums(shape)
    }

    /**
     * The native enums a CLASSPATH data class holds in its components — what its own `toString` prints, and what ktox
     * cannot change, since it emits no definition for such a class. A data class the SOURCES declare needs none of
     * this: [lowerDataClassToString] writes its `toString`.
     *
     * One level deep by design: a component that is itself a classpath data class holding an enum is found through
     * that component's own shape when it is printed, and walking arbitrary classpath graphs here would be a different
     * kind of promise.
     */
    private fun classpathComponentEnums(shape: TypeShape): List<NativeEnum> {
        if (shape.sourceDeclared || shape.isTypeParameter) return emptyList()
        val klass = forNameOrPropertyType(shape.fqn)?.kotlin ?: return emptyList()
        if (!runCatching { klass.isData }.getOrDefault(false)) return emptyList()
        val parameters = runCatching { klass.constructors.firstOrNull()?.parameters }.getOrNull().orEmpty()
        return parameters.mapNotNull { parameter ->
            val classifier = parameter.type.classifier as? kotlin.reflect.KClass<*> ?: return@mapNotNull null
            classifier.qualifiedName?.let { nativeEnumOf(it) }
        }
    }

    /** The name that stands for [enum] in the text being built, until [build] stamps what the emitters read. */
    private fun receiverFor(enum: NativeEnum): String {
        val name = "__ktox_enum_${enum.fqn.replace('.', '_')}"
        pending[name] = enum
        return name
    }

    /**
     * Refuses an identity read on an enum where a value has SEVERAL names and none of them is the one it means — all
     * range markers, or none (the engine's own truncated flag values, all zero). A value whose names include exactly
     * one that is not a marker answers that one ([NativeEnum.canonicalByValue]); a constant read answers itself.
     */
    private fun refuseAmbiguous(
        enum: NativeEnum,
        site: KtExpression,
        what: String,
    ) {
        val sharing = enum.ambiguous.firstOrNull() ?: return
        throw KtoxUnsupportedException(
            "ktox: $what on ${enum.simpleName} has no answer in the emitted code: the engine gives " +
                "${sharing.joinToString(", ") { "${enum.simpleName}.$it" }} one value, so a value does not say which " +
                "entry it came from (${KtoxUnsupportedException.locationOf(site)}). Read the value itself (`.value`), " +
                "or name the entry you mean.",
        )
    }

    /**
     * The entry [expr] IS, when it is a constant reference to one (`DOTATeam.FIRST`) — a constant answers its own
     * name, ordinal and order, which the engine's shared values cannot take away from it. Null for a value computed
     * at run time.
     */
    private fun constantEntryOf(
        expr: KtExpression,
        enum: NativeEnum,
    ): NativeEnumEntry? {
        val qualified = expr as? KtDotQualifiedExpression ?: return null
        val selector = qualified.selectorExpression as? KtNameReferenceExpression ?: return null
        // The expression's TYPE is already known to be the enum's, so a receiver that spells the enum and a selector
        // that names one of its entries is that entry: `DOTATeam.FIRST`, or the same written through its package.
        val receiverText = qualified.receiverExpression.text.substringAfterLast('.')
        if (receiverText != enum.simpleName) return null
        return enum.entries.firstOrNull { it.name == selector.getReferencedName() }
    }

    /**
     * Builds [text], moving each of [moved] into its `__ktox_vN` placeholder, and stamps every entry reference the
     * text holds with what the emitters read it from: the literal the entry declares
     * ([KtoxLoweringPass.ENUM_VALUE]) or its native name with the enum's own ([KtoxLoweringPass.ENUM_ENTRY]).
     */
    private fun build(
        text: String,
        vararg moved: KtExpression,
    ): KtExpression {
        val expression = factory.createExpression(text)
        stampSetViews(expression)
        // What this pass writes is the conversion: a later loop of it converts nothing in it again (a nullable entry's
        // `?.toString() ?: "null"`, written for a template, was wrapped once more by the `toString()` loop).
        for (written in expression.collectDescendantsOfType<KtQualifiedExpression>()) written.putUserData(WRITTEN_FORM, true)
        for ((index, node) in moved.withIndex()) {
            val slot =
                expression
                    .collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName() == "__ktox_v$index" }
                    .firstOrNull() ?: continue
            val moving = node.node
            moving.treeParent?.removeChild(moving)
            slot.node.treeParent.replaceChild(slot.node, moving)
        }
        stampEntryReferences(expression)
        stampNameReads(expression)
        pending.clear()
        pendingNames.clear()
        pendingPrinters.clear()
        pendingFloats.clear()
        pendingEntryMembers.clear()
        pendingSetViews.clear()
        return expression
    }

    /**
     * Stamps every `<subject>.name` this pass wrote with what the subject IS ([KtoxAnalysis.SYNTHESIZED_TYPE]) and
     * with the enum the read answers for ([KtoxLoweringPass.ENUM_IDENTITY_READ]).
     *
     * The frontend never saw these nodes, and a target decides a `name` read by the receiver's type: without the
     * stamps lua read a member of a bare value (nil) and C++ had no enum to ask.
     */
    /**
     * Stamps every map VIEW read this pass wrote (`<subject>.entries`) with the set it answers
     * ([KtoxAnalysis.SYNTHESIZED_TYPE]), by the text as WRITTEN: [build] stamps before the subjects move into their
     * `__ktox_vN` slots, since a moved subject's text is its own.
     */
    private fun stampSetViews(expression: PsiElement) {
        if (pendingSetViews.isEmpty()) return
        for (read in expression.collectDescendantsOfType<KtQualifiedExpression>()) {
            val fqn = pendingSetViews[read.text] ?: continue
            read.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, fqn)
        }
    }

    private fun stampNameReads(expression: PsiElement) {
        if (pendingEntryMembers.isNotEmpty()) {
            for (read in expression.collectDescendantsOfType<KtDotQualifiedExpression>()) {
                val member = pendingEntryMembers[read.text] ?: continue
                read.putUserData(KtoxLoweringPass.MAP_ENTRY_MEMBER, member)
            }
        }
        stampSetViews(expression)
        if (pendingFloats.isNotEmpty()) {
            // By TEXT, and over every expression rather than only a name: a map's value and a pair's field are read
            // through a dot (`__ktox_e0.key`), and those are exactly the subjects this pass wrote a conversion for.
            for (read in expression.collectDescendantsOfType<KtExpression>()) {
                val shape = pendingFloats[read.text] ?: continue
                read.putUserData(KtoxLoweringPass.FLOATING_STRING_FORM, shape.fqn.substringAfterLast('.'))
                read.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, shape.fqn)
            }
        }
        if (pendingPrinters.isNotEmpty()) {
            for (qualified in expression.collectDescendantsOfType<KtQualifiedExpression>()) {
                val call = qualified.selectorExpression as? KtCallExpression ?: continue
                if ((call.calleeExpression as? KtNameReferenceExpression)?.getReferencedName() != "toString") continue
                val receiver = qualified.receiverExpression
                val (shape, printer) = pendingPrinters[receiver.text] ?: continue
                receiver.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, shape.fqn)
                qualified.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, "kotlin.String")
                // The call of the enum's own function, as a call the frontend bound to it is ([KtoxLoweringPass.rewriteEnumMemberCall]).
                call.putUserData(
                    KtoxLoweringPass.RESOLVED_CALLEE,
                    ResolvedCallee(
                        valueParameters = emptyList(),
                        isExtension = false,
                        receiverFqn = shape.fqn,
                        declaration = printer,
                        memberEmission = MemberEmission("toString", "toString", "", emptyList(), false),
                        overridesAnyMember = true,
                    ),
                )
            }
        }
        if (pendingNames.isEmpty()) return
        for (qualified in expression.collectDescendantsOfType<KtDotQualifiedExpression>()) {
            if ((qualified.selectorExpression as? KtNameReferenceExpression)?.getReferencedName() != "name") continue
            val receiver = qualified.receiverExpression
            val shape = pendingNames[receiver.text] ?: continue
            receiver.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, shape.fqn)
            qualified.putUserData(KtoxLoweringPass.ENUM_IDENTITY_READ, shape.fqn.substringAfterLast('.'))
            qualified.putUserData(KtoxAnalysis.SYNTHESIZED_TYPE, "kotlin.String")
        }
    }

    private fun stampEntryReferences(expression: PsiElement) {
        for (qualified in expression.collectDescendantsOfType<KtDotQualifiedExpression>()) {
            val receiver = (qualified.receiverExpression as? KtNameReferenceExpression)?.getReferencedName() ?: continue
            val enum = pending[receiver] ?: continue
            val name = (qualified.selectorExpression as? KtNameReferenceExpression)?.getReferencedName() ?: continue
            val entry = enum.entries.firstOrNull { it.name == name } ?: continue
            val literal = entry.literal
            if (literal != null) {
                qualified.putUserData(KtoxLoweringPass.ENUM_VALUE, literal)
            } else {
                val native =
                    entry.nativeName
                        ?: error("ktox: ${enum.simpleName}.${entry.name} has neither a native name nor a literal")
                qualified.putUserData(KtoxLoweringPass.ENUM_ENTRY, enum.classNativeName to native)
            }
        }
    }

    private fun replace(
        original: KtExpression,
        replacement: KtExpression,
    ) {
        val node = original.node
        node.treeParent.replaceChild(node, replacement.node)
    }

    /**
     * Rewrites [original] as [text] with [original] itself MOVED into the text's `__ktox_v0` (and a copy into
     * `__ktox_v1` when [twice]), through a marker that holds its place while it moves.
     *
     * Node-level throughout: PSI's own `replace` inserts a COPY, which drops the entry stamps this pass writes (and
     * the frontend's analysis with them) — see [KtoxLoweringPass.insertMoved] for the same hazard.
     */
    private fun rewriteInPlace(
        original: KtExpression,
        text: String,
        twice: Boolean = false,
    ) {
        val marker = factory.createExpression("__ktox_slot")
        val originalNode = original.node
        val parent = originalNode.treeParent ?: return
        val copy = if (twice) original.copy() as KtExpression else null
        parent.replaceChild(originalNode, marker.node)
        val built = if (copy == null) build(text, original) else build(text, original, copy)
        marker.node.treeParent.replaceChild(marker.node, built.node)
    }
}
