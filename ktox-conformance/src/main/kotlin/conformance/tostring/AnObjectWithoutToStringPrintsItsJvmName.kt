package conformance.tostring.anobjectwithouttostringprintsitsjvmname

// An object no toString overrides prints its JVM name and an identity hash, as a class's instance does.
object Solo

object Other {
    val size = 2
}

fun name(value: Any): String = value.toString().substringBefore('@')

fun probe(): String = name(Solo) + "|" + name(Other) + "|" + Other.size
