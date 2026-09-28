package conformance.functionvalue.afunctiontypenestedinanothertypekeepsitsownparentheses

fun probe(): String {
    val steps: List<(Int) -> Int> = listOf({ n: Int -> n + 1 }, { n: Int -> n * 2 })
    var value = 3
    for (step in steps) value = step(value)
    return "$value"
}
