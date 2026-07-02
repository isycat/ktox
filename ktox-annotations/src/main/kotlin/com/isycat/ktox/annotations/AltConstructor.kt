package com.isycat.ktox.annotations

/**
 * Marks a class as using alternate constructor call syntax, e.g. for lua (`ClassName(...)`)
 * instead of the default `ClassName:new(...)`.
 *
 * In the ktox-lua example, this annotation is a neutral alias for
 * `com.isycat.ktox.lua.CallConstructorClass` but lives entirely in ktox-annotations,
 * so projects that only depend on ktox-annotations (and not on ktox-lua or ktox-core)
 * can annotate classes without any additional transitive dependency on the ktox plugin suite.
 *
 * This is intended for use in typings libraries (engine-binding modules) that should be declarative
 * and only depend on the stable ktox-annotations, not transpiler logic.
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
annotation class AltConstructor
