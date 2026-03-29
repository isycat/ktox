package com.isycat.ktox.cpp

import com.isycat.ktox.annotations.LanguageType

/**
 * Language type marker for C++.
 *
 * Use this with [@KtoxLibrarySource][com.isycat.ktox.annotations.KtoxLibrarySource]
 * to identify C++ as the target language:
 * ```kotlin
 * @file:KtoxLibrarySource(language = Cpp::class)
 * ```
 */
interface Cpp : LanguageType
