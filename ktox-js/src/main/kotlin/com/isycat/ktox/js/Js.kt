package com.isycat.ktox.js

import com.isycat.ktox.annotations.LanguageType

/**
 * Language type marker for JavaScript.
 *
 * Use this with [@KtoxLibrarySource][com.isycat.ktox.annotations.KtoxLibrarySource]
 * to identify JavaScript as the target language:
 * ```kotlin
 * @file:KtoxLibrarySource(language = Js::class)
 * ```
 */
interface Js : LanguageType
