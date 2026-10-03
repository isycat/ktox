package conformance.anyelement.anywithoutapredicateasksforanelement

// `any()` without a predicate asks whether there is an element at all: of a list, a set, a map, a String, a range and
// a sequence, empty or not.
fun probe(): String =
    listOf(
        listOf(1).any(),
        emptyList<Int>().any(),
        setOf<String>().any(),
        mapOf(1 to 2).any(),
        emptyMap<Int, Int>().any(),
        "x".any(),
        "".any(),
        (1..3).any(),
        (1..0).any(),
        sequenceOf(1, 2).any(),
        sequenceOf(1, 2).filter { it > 5 }.any(),
    ).joinToString(",")
