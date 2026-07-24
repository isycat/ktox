package com.isycat.ktox.cpp.transpiler

/**
 * C++ name for a Kotlin parameter / destructuring entry at [index]. Kotlin allows the `_`
 * placeholder to REPEAT within one parameter list (`{ _, _, _ -> }`) and destructuring, but C++
 * rejects duplicate parameter names and duplicate structured-binding identifiers
 * ("redeclaration of '_'") — pocket2 KTOX-ISSUES #70, mirroring the JS fix. Placeholders are
 * uniquified by position: the first stays `_`, later ones become `__1`, `__2`, …. Real names
 * pass through unchanged.
 */
internal fun cppParamName(
    name: String?,
    index: Int,
): String =
    when {
        name != null && name != "_" -> name
        index == 0 -> "_"
        else -> "__$index"
    }
