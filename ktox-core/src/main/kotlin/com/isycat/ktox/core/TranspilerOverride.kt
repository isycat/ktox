package com.isycat.ktox.core

import kotlin.annotation.AnnotationRetention
import kotlin.annotation.AnnotationTarget
import kotlin.annotation.Target
import kotlin.reflect.KClass

/**
 * Marks an annotation as providing a custom transpiler for the annotated target.
 */
@Target(AnnotationTarget.ANNOTATION_CLASS)
@Retention(AnnotationRetention.RUNTIME)
annotation class KtTranspilerOverride(
    val transpilerClass: KClass<out KtElementTranspiler<*>>,
    val target: AnnotationTarget
)
