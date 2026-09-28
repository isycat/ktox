package conformance.runtimeglobalshadow.parametersnamedlikeluaglobals

fun shadowedParameters(setmetatable: Int, getmetatable: Int): String {
    val pairs = mapOf("k" to setmetatable + getmetatable)
    var total = 0
    for ((_, v) in pairs) total += v
    return "$total,$setmetatable,$getmetatable"
}

fun probe(): String = shadowedParameters(1, 2)
