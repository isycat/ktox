package conformance.propertydelegation.acompiledclasspathdelegateisrejectedloudly

val seeded: String by lazyOf("x")

fun probe(): String = seeded
