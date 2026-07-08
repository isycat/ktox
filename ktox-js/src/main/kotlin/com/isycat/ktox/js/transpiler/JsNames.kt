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
