package com.isycat.ktox.lua.probe

fun varMixed(
    prefix: String,
    vararg xs: Int,
    suffix: String = "!",
): String = prefix + xs.joinToString(",") + suffix

fun caseVarargTrailingNamed(): String = varMixed("[", 1, 2, 3, suffix = "]")

fun caseVarargTrailingDefault(): String = varMixed("[", 1, 2, 3)

