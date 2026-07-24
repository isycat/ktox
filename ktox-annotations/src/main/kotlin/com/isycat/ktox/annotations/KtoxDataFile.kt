package com.isycat.ktox.annotations

/**
 * Marks a source FILE as DECLARATIVE DATA: nothing but object construction, property
 * assignment, and literal collection building against source-declared types (typically
 * generated configuration/localization tables).
 *
 * Files carrying this annotation are EXCLUDED from the transpiler's compiler type
 * analysis (the K1 oracle). Their types resolve from declared source signatures, which
 * is exact for declarative shapes — while full analysis costs milliseconds PER
 * STATEMENT (tower call resolution of every assignment), so a 10k-line data table adds
 * tens of seconds to every build for zero resolution value.
 *
 * The contract: the file must not rely on smart casts, contract narrowing, or extern
 * accessor inference. If it does, those expressions fall back to declared-signature
 * resolution — for anything cleverer, drop the annotation.
 *
 * ```kotlin
 * @file:KtoxDataFile
 * package com.example.config
 * ```
 */
@Target(AnnotationTarget.FILE)
@Retention(AnnotationRetention.SOURCE)
annotation class KtoxDataFile
