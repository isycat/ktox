package com.isycat.ktox.core

import org.jetbrains.kotlin.psi.KtElement
import kotlin.reflect.KClass

/**
 * Marks an annotation as providing a custom transpiler for the annotated target.
 */
@Target(AnnotationTarget.ANNOTATION_CLASS)
@Retention(AnnotationRetention.RUNTIME)
annotation class KtTranspilerOverride<T : KtElement>(
    val transpilerClass: KClass<out KtElementTranspiler<out T>>,
    val target: AnnotationTarget,
)

// TODO: add annotations for different annotation targets, so we get typing.
