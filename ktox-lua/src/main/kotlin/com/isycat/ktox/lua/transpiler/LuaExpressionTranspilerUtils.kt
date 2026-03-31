package com.isycat.ktox.lua.transpiler

import com.isycat.ktox.core.KotlinMetadata
import com.isycat.ktox.core.NullSafeChain
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.extractNullSafeChain
import com.isycat.ktox.core.hasDestructuringLambdaArg
import org.jetbrains.kotlin.psi.*

/**
 * Returns true when [expr] is (or contains) a `.asSequence()` call as part of
 * a chain of ITERABLE_FUNCTIONS, meaning [expr] evaluates to a [KtoxSequence].
 *
 * Used by [LuaExpressionTranspiler.transpileDotFallback] to decide whether to
 * emit method-call style (`seq:filter(fn)`) instead of the standalone wrapper
 * style (`ktox_filter(seq, fn)`).
 *
 * Example true cases:
 *   - `t.asSequence()`           → direct asSequence call
 *   - `t.asSequence().filter{…}` → intermediate op on top of asSequence
 */
fun isInSequenceChain(expr: KtExpression): Boolean {
    var current: KtExpression = expr
    while (current is KtDotQualifiedExpression) {
        val selector = current.selectorExpression
        if (selector is KtCallExpression) {
            val name = (selector.calleeExpression as? KtNameReferenceExpression)?.getReferencedName()
            if (name == "asSequence") return true
            // Continue walking only if the selector is a known sequence/iterable op.
            if (name == null || name !in KotlinMetadata.ITERABLE_FUNCTIONS) return false
        } else {
            return false
        }
        current = current.receiverExpression
    }
    return false
}

/**
 * If [call] has exactly one argument that is a null-safe chain (possibly
 * wrapped in `?:`), return the chain; otherwise return null.
 */
fun singleArgNullSafeChain(call: KtCallExpression): NullSafeChain? {
    val args = call.valueArguments
    if (args.size != 1) return null
    return args[0].getArgumentExpression().extractNullSafeChain()
}

/**
 * Emit a `ktox_<name>(receiver, args)` call, handling the case where [args]
 * is empty to avoid an invalid trailing comma: `ktox_sum(t, )`.
 */
fun ktoxCall(
    name: String,
    receiver: String,
    args: String,
): String = if (args.isEmpty()) "ktox_$name($receiver)" else "ktox_$name($receiver, $args)"

/** True when [name] should be routed through a `ktox_<name>` helper. */
fun isKtoxLibFunction(name: String): Boolean =
    name in KotlinMetadata.SCOPE_FUNCTIONS ||
        name in KotlinMetadata.ITERABLE_FUNCTIONS ||
        name in KotlinMetadata.MAP_FUNCTIONS ||
        name in KotlinMetadata.STRING_FUNCTIONS

fun LuaExpressionTranspiler.transpileIfExpression(
    e: KtIfExpression,
    context: TranspilerContext,
): String {
    // Inline ternary – best effort
    val cond = transpileExpression(e.condition, context)
    val then = singleExpression(e.then, context)
    val els = singleExpression(e.`else`, context)
    return "($cond and $then or $els)"
}

fun LuaExpressionTranspiler.singleExpression(
    e: KtExpression?,
    context: TranspilerContext,
): String {
    if (e == null) return "nil"
    if (e is KtBlockExpression) {
        val statement = e.statements
        if (statement.size == 1) return transpileExpression(statement[0], context)
    }
    return transpileExpression(e, context)
}

fun LuaExpressionTranspiler.transpileExpression(
    e: KtExpression?,
    context: TranspilerContext,
): String = asExpression(e, context)

/**
 * Emit the `do...end` block for a null-safe chain, calling [onFinalVar]
 * with the name of the last `__tN` local so the caller can emit the
 * assignment or call.
 */
fun LuaExpressionTranspiler.emitNullSafeBlock(
    chain: NullSafeChain,
    context: TranspilerContext,
    onFinalVar: (String) -> Unit,
) {
    val writer = getTranspilerWriter()
    writer.beginBlock("do")
    writer.line("local __t0 = ${transpileExpression(chain.root, context)}")
    for ((i, step) in chain.steps.withIndex()) {
        val prev = "__t$i"
        val next = "__t${i + 1}"
        val stepLua =
            when (step) {
                is KtCallExpression -> {
                    val name =
                        (step.calleeExpression as? KtNameReferenceExpression)
                            ?.getReferencedName() ?: transpileExpression(step.calleeExpression, context)
                    val args = transpileArgs(step, context)
                    if (isKtoxLibFunction(name)) {
                        val effectiveName =
                            LuaExpressionTranspiler.MAP_ENTRY_ROUTING[name]
                                ?.takeIf { step.hasDestructuringLambdaArg }
                                ?: name
                        "($prev ~= nil) and ${ktoxCall(effectiveName, prev, args)} or nil"
                    } else if (name == "toString" && args.isEmpty()) {
                        "($prev ~= nil) and tostring($prev) or nil"
                    } else {
                        "($prev ~= nil) and $prev:$name($args) or nil"
                    }
                }

                is KtNameReferenceExpression -> {
                    "($prev ~= nil) and $prev.${step.getReferencedName()} or nil"
                }

                else -> {
                    "($prev ~= nil) and $prev.${transpileExpression(step, context)} or nil"
                }
            }
        writer.line("local $next = $stepLua")
    }
    val finalVar = "__t${chain.steps.size}"
    onFinalVar(finalVar)
    writer.endBlock()
}
