package com.isycat.ktox.lua

import com.isycat.ktox.core.KtTranspilerOverride
import org.jetbrains.kotlin.psi.KtClass

/**
 * Annotation to change the Lua constructor call for a class from `ClassName:new(...)`
 * to `ClassName(...)`.
 *
 * This is useful for Lua libraries that use a `__call` metamethod on the class table
 * instead of a dedicated constructor function like `new`.
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@KtTranspilerOverride<KtClass>(
    transpilerClass = CallConstructorClassTranspiler::class,
    target = AnnotationTarget.CLASS,
)
annotation class CallConstructorClass
