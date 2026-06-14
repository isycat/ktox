package com.isycat.ktox.core

import org.jetbrains.kotlin.psi.KtElement
import kotlin.reflect.KClass

/**
 * Marks an annotation as providing a custom transpiler for the annotated target.
 *
 * This annotation is **repeatable**: you may attach multiple [KtTranspilerOverride] instances
 * to the same annotation class to handle different element kinds.  When a class and an object
 * are both annotated with the same annotation, ktox selects the most-specific override for
 * the element being transpiled — i.e. the one whose [transpilerClass] implements the narrowest
 * applicable transpiler interface ([KtClassTranspiler] beats [KtClassOrObjectTranspiler] for a
 * `KtClass`, [KtObjectTranspiler] beats [KtClassOrObjectTranspiler] for a `KtObjectDeclaration`,
 * and [KtClassOrObjectTranspiler] beats a plain [KtElementTranspiler] for either).
 *
 * Example — single annotation that dispatches to different transpilers for classes vs objects:
 * ```kotlin
 * @KtTranspilerOverride<KtClass>(transpilerClass = PanoramaClassTranspiler::class, target = AnnotationTarget.CLASS)
 * @KtTranspilerOverride<KtObjectDeclaration>(transpilerClass = PanoramaObjectTranspiler::class, target = AnnotationTarget.CLASS)
 * @Target(AnnotationTarget.CLASS)
 * annotation class PanoramaView
 * ```
 *
 * Example — single transpiler that handles both via [KtClassOrObjectTranspiler]:
 * ```kotlin
 * @KtTranspilerOverride<KtClassOrObject>(transpilerClass = PanoramaViewTranspiler::class, target = AnnotationTarget.CLASS)
 * @Target(AnnotationTarget.CLASS)
 * annotation class PanoramaView
 * ```
 *
 * @param transpilerClass the transpiler implementation to use when the annotated annotation is
 *   found on an element.
 * @param target the annotation target this override applies to (e.g. [AnnotationTarget.CLASS]).
 * @param cleanAnnotation an optional "neutral" annotation from a lightweight module (such as
 *   ktox-annotations) that should be treated as equivalent to this annotation at transpile time.
 *   Defaults to [Annotation] (no alias).  Set this when you want downstream projects to be able to
 *   opt into the same transpile behaviour using only a dependency on ktox-annotations, without
 *   depending on ktox-lua or ktox-core.  For example, `@CallConstructorClass` sets
 *   `cleanAnnotation = AltConstructor::class` so that `@AltConstructor` on a class triggers the
 *   same transpiler without any dependency on ktox-lua.
 */
@Target(AnnotationTarget.ANNOTATION_CLASS)
@Retention(AnnotationRetention.RUNTIME)
@Repeatable
annotation class KtTranspilerOverride<T : KtElement>(
    val transpilerClass: KClass<out KtElementTranspiler<out T>>,
    val target: AnnotationTarget,
    val cleanAnnotation: KClass<out Annotation> = Annotation::class,
)
