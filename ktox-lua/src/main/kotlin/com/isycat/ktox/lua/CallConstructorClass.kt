package com.isycat.ktox.lua

import com.isycat.ktox.annotations.AltConstructor
import com.isycat.ktox.core.KtTranspilerOverride
import org.jetbrains.kotlin.psi.KtClass

/**
 * Annotation to change the Lua constructor call for a class from `ClassName:new(...)`
 * to `ClassName(...)`.
 *
 * This is useful for Lua libraries that use a `__call` metamethod on the class table
 * instead of a dedicated constructor function like `new`.
 *
 * The [AltConstructor] annotation from `ktox-annotations` is a neutral alias for this
 * annotation: classes annotated with `@AltConstructor` are transpiled identically to
 * classes annotated with `@CallConstructorClass`.  Use `@AltConstructor` in projects
 * that only depend on `ktox-annotations` and must not take a direct dependency on
 * `ktox-lua` or `ktox-core`.
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@KtTranspilerOverride<KtClass>(
    transpilerClass = CallConstructorClassTranspiler::class,
    target = AnnotationTarget.CLASS,
    cleanAnnotation = AltConstructor::class,
)
annotation class CallConstructorClass
