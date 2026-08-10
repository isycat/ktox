package com.isycat.ktox.js.transpiler

/**
 * JS name for a Kotlin parameter / destructuring entry at [index]. Kotlin allows the `_` placeholder to
 * REPEAT within one parameter list (`{ _, _, _ -> }`), but JS rejects duplicate parameter names in class
 * bodies and strict contexts (SyntaxError: "Duplicate parameter name not allowed in this context") — and
 * duplicate bindings in array destructuring likewise. Placeholders are therefore uniquified by position:
 * the first stays `_`, later ones become `__1`, `__2`, …. Real names pass through unchanged.
 */
internal fun jsParamName(
    name: String?,
    index: Int,
): String =
    when {
        name != null && name != "_" -> name
        index == 0 -> "_"
        else -> "__$index"
    }

/**
 * The JS parameter text for a Kotlin lambda parameter at [index] — an ARRAY-DESTRUCTURING PATTERN
 * when the Kotlin parameter destructures, and [jsParamName] otherwise.
 *
 * Neither `lambdaStr` nor `transpileLambda` looked at `destructuringDeclaration`, and a
 * destructuring parameter's `name` is null, so `{ (_, v) -> n += v }` emitted `((_) => { n += v; })`
 * — the component names became FREE identifiers and it was `ReferenceError: v is not defined` at
 * first use. `(k, v)` IS the canonical Kotlin map idiom, and the same hole hit `map`, `filter`,
 * `sortedBy`, `associate` and every other lambda over a Pair. The statement forms were already
 * correct (`const [a, b] = p`, `for (const [k, v] of …)`), so the two paths disagreed.
 *
 * The pattern is correct for any element that is a 2-element array, which is how a Pair renders and
 * how the `entries` lowering builds its records. Placeholders keep [jsParamName]'s uniquifying, so
 * `{ (_, _) -> }` cannot produce duplicate bindings (a SyntaxError in strict contexts).
 */
internal fun jsLambdaParam(
    param: org.jetbrains.kotlin.psi.KtParameter,
    index: Int,
): String {
    val entries = param.destructuringDeclaration?.entries ?: return jsParamName(param.name, index)
    return entries.mapIndexed { i, entry -> jsParamName(entry.name, i) }.joinToString(", ", "[", "]")
}
