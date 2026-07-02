package js

/**
 * Test fixture: a compiled `@JvmInline value class` so transpiler tests can exercise value-class
 * `.value` identity lowering (the wrapper is erased; `slot.value` is just `slot`). Mirrors how real
 * value classes like `EntityIndex` appear on a consumer's classpath.
 */
@JvmInline
value class Slot(
    val value: Int,
)
