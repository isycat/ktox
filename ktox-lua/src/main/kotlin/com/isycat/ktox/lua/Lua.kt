package com.isycat.ktox.lua

import com.isycat.ktox.annotations.LanguageType

/**
 * Language type marker for Lua.
 *
 * Use this with [@KtoxLibrarySource][com.isycat.ktox.annotations.KtoxLibrarySource]
 * to identify Lua as the target language:
 * ```kotlin
 * @file:KtoxLibrarySource(language = Lua::class)
 * ```
 */
interface Lua : LanguageType
