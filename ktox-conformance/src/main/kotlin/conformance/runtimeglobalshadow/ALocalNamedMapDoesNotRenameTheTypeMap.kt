package conformance.runtimeglobalshadow.alocalnamedmapdoesnotrenamethetypemap

fun besideTheTypesOfTheSameName(): String {
    val Map = 4
    val String = "s"
    val byKey: Map<String, Int> = mapOf("a" to Map)
    return "${byKey["a"]},$String"
}

fun probe(): String = besideTheTypesOfTheSameName()
