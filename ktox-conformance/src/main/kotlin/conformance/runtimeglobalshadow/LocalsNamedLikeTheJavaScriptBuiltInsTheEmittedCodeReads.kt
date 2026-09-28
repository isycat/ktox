package conformance.runtimeglobalshadow.localsnamedlikethejavascriptbuiltinstheemittedcodereads

fun shadowed(): String {
    val Math = 2
    val Set = 3
    val Map = 4
    val Number = 5
    val half = 7 / Math
    val unique = setOf("a", "b", "a")
    val byKey = mapOf("k" to Map)
    return "$half,${unique.size},${byKey["k"]},$Set,$Number"
}

fun probe(): String = shadowed()
