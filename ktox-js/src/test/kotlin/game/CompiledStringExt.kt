package game

/**
 * Classpath fixture (compiled like a Maven-distributed ktox library): call sites for
 * jar-declared extensions must route to the bundled scoped function (KTOX-ISSUES #16).
 */
fun String.compiledShout(): String = this + "!"
