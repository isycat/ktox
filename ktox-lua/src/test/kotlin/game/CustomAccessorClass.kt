package game

/**
 * Compiled test dependency class used to verify that properties with custom
 * getter/setter bodies in source files are correctly routed through their
 * generated accessor methods at call sites.
 *
 * No @NativeName annotations: the routing relies on PSI getter/setter body detection.
 */
class CustomAccessorClass {
    /** Expression getter — read access must route through getComputedVal(). */
    val computedVal: Int get() = 42

    /** Block getter + setter — read access via getCounter(), write via setCounter(). */
    var counter: Int
        get() {
            return 0
        }
        set(value) {
            println("counter set to $value")
        }

    /** Plain property (no custom getter/setter) — must remain direct field access. */
    var plainProp: String = "hello"
}
