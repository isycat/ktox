package lua

import com.isycat.ktox.lua.CallConstructorClass

/**
 * Compiled test dependency class used to verify that @CallConstructorClass annotations
 * on classpath dependencies (not source files) are correctly resolved across project
 * boundaries.
 */
@CallConstructorClass
class CallConstructorLibClass(
    val value: Int,
)
