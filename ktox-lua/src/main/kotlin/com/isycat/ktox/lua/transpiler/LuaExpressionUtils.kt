package com.isycat.ktox.lua.transpiler

import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.fieldBackedAbstractProperties
import com.isycat.ktox.core.implementedSourceInterfaceNames
import org.jetbrains.kotlin.psi.*

/**
 * Records the SOURCE interfaces [cls] implements on its emitted table, so `x is SomeInterface`
 * has something to match at runtime.
 *
 * A lua class table carries one base link; an interface contributes nothing to it, so before this
 * every marker-interface `is` check was unconditionally false (#175). Names, not table references:
 * a reference would be nil whenever the interface's file loads later (declaration order, require
 * cycles). `ktox_isinstance` walks the class chain and consults each level's list.
 */
fun emitInterfaceMembership(
    cls: KtClassOrObject,
    name: String,
    context: TranspilerContext,
) {
    val interfaces = cls.implementedSourceInterfaceNames { context.expressionTranspiler.resolveSourceSymbols(it) }
    if (interfaces.isEmpty()) return
    context.writer.line("$name.__ktox_interfaces = {${interfaces.joinToString(", ") { "\"$it\"" }}}")
}

/**
 * Emits the accessor a supertype-typed read goes through for every ABSTRACT property [cls] backs
 * with a plain FIELD — `function Card:getName() return self.name end`.
 *
 * The reading half of [com.isycat.ktox.core.isAbstractMember]: a call site typed as the interface
 * cannot know whether the implementor in hand stores the value or computes it, so it always calls,
 * and the stored ones have to answer that call. Without this the routing would be the mirror image
 * of the bug it fixes — every FIELD-backed implementor nil at the same use sites.
 *
 * Shared rather than owned by [LuaClassTranspiler] because a class emitted by ANOTHER transpiler is
 * the same class: a host-framework class backing an abstract property with a field went on answering
 * nil after the read became a call, and the rule it guarded with it.
 */
fun emitAbstractPropertyAccessors(
    cls: KtClassOrObject,
    name: String,
    context: TranspilerContext,
) {
    val resolveClass = { simple: String ->
        context.expressionTranspiler.resolveSourceSymbol(simple) as? KtClassOrObject
    }
    for (backing in cls.fieldBackedAbstractProperties(resolveClass)) {
        val suffix = backing.sourceName.replaceFirstChar { it.uppercaseChar() }
        context.writer.line("function $name:get$suffix() return self.${backing.fieldName} end")
        if (backing.isMutable) {
            context.writer.line("function $name:set$suffix(value) self.${backing.fieldName} = value end")
        }
        context.writer.line()
    }
}

/**
 * Parenthesizes [operand] when it renders as a top-level `and`/`or` chain (safe-call chains,
 * inline-if forms: `guard and value or nil`). Lua's comparison operators bind TIGHTER than
 * `and`/`or`, so an unparenthesized operand silently re-associates: `a == b and b:f()` parses
 * as `(a == b) and b:f()` — a comparison against the RECEIVER, permanently false (#172).
 *
 * Every site that splices a rendered expression into a lua comparison must go through this:
 * binary expressions, and the implicit subject equality a `when` branch expands to.
 */
internal fun parenthesizeAndOrChain(operand: String): String =
    if (operand.hasTopLevelKeyword(" and ", " or ")) "($operand)" else operand

/**
 * Parenthesizes a CONDITION that renders as a top-level `or` chain, for splicing into the
 * `cond and then or else` ternary.
 *
 * Lua binds `and` tighter than `or`, so `a or b and t or e` parses as `a or (b and t) or e`:
 * a true `a` short-circuits the whole expression to the BOOLEAN `true`, and the caller's first
 * arithmetic on it throws (#181). A top-level `and` needs no help — it shares `and`'s precedence
 * and left associativity — and comparisons bind tighter than both, so this stays quiet for the
 * ordinary `if (a == b)` shape.
 *
 * Decided on the RENDERED lua rather than the Kotlin shape: `||` is the only lowering that emits
 * a top-level `or` into a condition TODAY, and pinning the check to that fact would make every
 * future lowering a fresh instance of this bug.
 */
internal fun parenthesizeOrChain(condition: String): String =
    if (condition.hasTopLevelKeyword(" or ")) "($condition)" else condition

/**
 * Whether the rendered lua in [this] contains one of [keywords] OUTSIDE all brackets and string
 * literals — i.e. one that would compete with an adjacent operator instead of being contained.
 */
private fun String.hasTopLevelKeyword(vararg keywords: String): Boolean {
    var depth = 0
    var i = 0
    while (i < length) {
        when (val c = this[i]) {
            '(', '{', '[' -> depth++
            ')', '}', ']' -> depth--
            '"', '\'' -> {
                i++
                while (i < length && this[i] != c) {
                    if (this[i] == '\\') i++
                    i++
                }
            }
        }
        if (depth == 0 && keywords.any { startsWith(it, i) }) return true
        i++
    }
    return false
}

/**
 * Escapes a Kotlin string for use in Lua source.
 */
fun String.escapeLua(): String =
    this
        .replace("\\", "\\\\")
        .replace("\n", "\\n")
        .replace("\r", "\\r")
        .replace("\t", "\\t")
        .replace("\"", "\\\"")
        .replace("\'", "\\\'")
