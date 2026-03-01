package com.isycat.ktox.lua.annotation

import org.jetbrains.kotlin.psi.KtAnnotated

private const val DOTA2_CLASS_ANNOTATION = "Dota2Class"

/**
 * Returns `true` when the element carries a `@Dota2Class` annotation,
 * indicating it should be lowered using the `class({})` idiom rather than
 * the default Lua metatable pattern.
 */
fun KtAnnotated.isDota2Class(): Boolean =
    annotationEntries.any { it.shortName?.asString() == DOTA2_CLASS_ANNOTATION }
