package lua

import com.isycat.ktox.annotations.AltConstructor

/**
 * Compiled test dependency class used to verify that @AltConstructor annotations
 * on classpath dependencies (not source files) are correctly resolved across project
 * boundaries, triggering the same transpiler as @CallConstructorClass.
 */
@AltConstructor
class AltConstructorLibClass(
    val value: Int,
)
