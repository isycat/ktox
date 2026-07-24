package com.isycat.ktox.core

import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtLambdaExpression

/**
 * Utility to reorder Kotlin call arguments to match the parameter order of the
 * resolved function or constructor.
 */
object KtArgumentReorderer {
    /**
     * Reorders arguments of [call] to match the parameter order of the function/constructor.
     *
     * @param call The call expression whose arguments are being reordered.
     * @param fileTranspiler The transpiler for the file containing the call, used for symbol resolution.
     * @return A list of [KtExpression] objects in the correct order, with nulls for missing arguments.
     */
    fun reorderArguments(
        call: KtCallExpression,
        fileTranspiler: KtFileTranspiler,
    ): List<KtExpression?> = reorderArgumentsInternal(call, fileTranspiler, preservePlaceholders = false)

    /**
     * Reorders arguments like [reorderArguments], but preserves missing parameter slots as nulls
     * when parameter metadata is available.
     */
    fun reorderArgumentsWithPlaceholders(
        call: KtCallExpression,
        fileTranspiler: KtFileTranspiler,
    ): List<KtExpression?> = reorderArgumentsInternal(call, fileTranspiler, preservePlaceholders = true)

    /**
     * Reorders an explicit argument list against known [paramNames] — the call-free variant
     * for shapes with no [KtCallExpression] (a super-type call entry `: Super(...)`, whose
     * source-order emission silently misbound named/partial arguments; KTOX-ISSUES #14).
     * Omitted slots stay as null placeholders.
     */
    fun reorderValueArguments(
        args: List<org.jetbrains.kotlin.psi.ValueArgument>,
        paramNames: List<String?>,
    ): List<KtExpression?> = reorderAgainstParams(args, paramNames, preservePlaceholders = true)

    private fun reorderArgumentsInternal(
        call: KtCallExpression,
        fileTranspiler: KtFileTranspiler,
        preservePlaceholders: Boolean,
    ): List<KtExpression?> {
        val args = call.valueArguments
        if (args.isEmpty()) return emptyList()

        // Trailing lambdas (outside parentheses) appear in BOTH lambdaArguments AND
        // valueArguments due to a PSI quirk. We exclude them from valueArguments here
        // to avoid double-counting; they are handled separately at each call site.
        val trailingLambdaExprs: Set<KtLambdaExpression> =
            call.lambdaArguments.mapNotNull { it.getLambdaExpression() }.toSet()

        val filteredArgs =
            args.filter { va ->
                val argExpr = va.getArgumentExpression()
                argExpr !is KtLambdaExpression || argExpr !in trailingLambdaExprs
            }

        // If there are no named arguments, return expressions as-is unless placeholders are requested.
        if (filteredArgs.none { it.isNamed() }) {
            if (!preservePlaceholders) return filteredArgs.map { it.getArgumentExpression() }
            val paramNames = KtSymbolResolver.resolveParameterNames(call, fileTranspiler)
            if (paramNames.isEmpty()) return filteredArgs.map { it.getArgumentExpression() }
            // Preserve omitted slots as null placeholders so language backends can decide
            // whether to materialize them (e.g. `nil` for defaulted parameters).
            val rearranged = Array<KtExpression?>(paramNames.size) { null }
            val unmatched = mutableListOf<KtExpression?>()
            for (i in filteredArgs.indices) {
                val expr = filteredArgs[i].getArgumentExpression()
                // Extra positional args (beyond resolved parameter count) are kept as unmatched
                // and appended after the rearranged slots. When preservePlaceholders is true,
                // this keeps placeholder alignment for declared params while still preserving
                // all original source arguments.
                if (i < rearranged.size) rearranged[i] = expr else unmatched.add(expr)
            }
            val result = rearranged.toMutableList()
            result.addAll(unmatched)
            return result
        }

        // Resolve the function/constructor to get parameter names.
        val paramNames = KtSymbolResolver.resolveParameterNames(call, fileTranspiler)

        if (paramNames.isEmpty()) return filteredArgs.map { it.getArgumentExpression() }

        return reorderAgainstParams(filteredArgs, paramNames, preservePlaceholders)
    }

    private fun reorderAgainstParams(
        filteredArgs: List<org.jetbrains.kotlin.psi.ValueArgument>,
        paramNames: List<String?>,
        preservePlaceholders: Boolean,
    ): List<KtExpression?> {
        if (paramNames.isEmpty()) return filteredArgs.map { it.getArgumentExpression() }

        val rearranged = Array<KtExpression?>(paramNames.size) { null }
        val unmatched = mutableListOf<KtExpression?>()

        for (i in filteredArgs.indices) {
            val arg = filteredArgs[i]
            val expr = arg.getArgumentExpression()
            val name = arg.getArgumentName()?.asName?.asString()

            if (name != null) {
                val idx = paramNames.indexOfFirst { it == name }
                if (idx != -1) {
                    rearranged[idx] = expr
                } else {
                    // Try to match "argN" fallback for reflection-based names
                    val argNMatch = Regex("arg(\\d+)").matchEntire(name)
                    val argNIdx = argNMatch?.groupValues?.get(1)?.toIntOrNull()
                    if (argNIdx != null && argNIdx < rearranged.size) {
                        rearranged[argNIdx] = expr
                    } else {
                        unmatched.add(expr)
                    }
                }
            } else {
                // Positional argument.
                // Known limitation (docs/known-limitations.md): a `vararg` followed by another
                // parameter (reachable only by naming it) misplaces positional vararg elements here —
                // the element is written into the trailing parameter's slot, then overwritten by the
                // named argument, silently dropping it.
                if (i < rearranged.size) {
                    rearranged[i] = expr
                } else {
                    unmatched.add(expr)
                }
            }
        }

        val result = mutableListOf<KtExpression?>()
        for (item in rearranged) {
            if (preservePlaceholders || item != null) result.add(item)
        }
        result.addAll(unmatched)

        return result
    }
}
