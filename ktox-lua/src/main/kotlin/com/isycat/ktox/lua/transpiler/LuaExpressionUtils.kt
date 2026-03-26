package com.isycat.ktox.lua.transpiler

import org.jetbrains.kotlin.psi.*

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
        .replace("[", "\\[")
        .replace("]", "\\]")
