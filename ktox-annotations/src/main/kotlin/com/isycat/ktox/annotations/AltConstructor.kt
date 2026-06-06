package com.isycat.ktox.annotations

/**
 * Marks a class as using alternate constructor call syntax (`ClassName(...)`) instead of the
 * default `ClassName:new(...)` used by ktox-lua.
 *
 * This annotation is a neutral alias for
 * `com.isycat.ktox.lua.CallConstructorClass` that lives entirely in ktox-annotations,
 * so projects that only depend on ktox-annotations (and not on ktox-lua or ktox-core)
 * can annotate classes without any additional transitive dependency on the ktox plugin suite.
 *
 * When ktox-lua transpiles a class carrying this annotation it applies the same transpiler as
 * `@CallConstructorClass`: constructor call sites are emitted as `ClassName(args)` and a
 * `__call` metamethod is added to Kotlin-defined class tables at runtime.
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
annotation class AltConstructor
