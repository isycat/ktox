package conformance.hashcodes.avaluehashesaskotlinhashesit

// A value's hashCode is the number Kotlin computes for it - a String's, a number's, a Char's, a Boolean's, a list's,
// a set's, a map's, a Pair's and a data class's - so every target that hashes the same value answers the same number.
// A negative Long and a whole Double in lua and panorama, and text outside ASCII in lua, are known limitations.
data class Point(val x: Int, val label: String, val tags: List<String>)

fun probe(): String =
    listOf(
        "".hashCode(),
        "hello".hashCode(),
        "Pocket Monsters 2".hashCode(),
        42.hashCode(),
        (-7).hashCode(),
        123456789012L.hashCode(),
        true.hashCode(),
        false.hashCode(),
        'A'.hashCode(),
        1.5.hashCode(),
        0.0.hashCode(),
        listOf(1, 2, 3).hashCode(),
        listOf("a", null, "b").hashCode(),
        emptyList<Int>().hashCode(),
        setOf("x", "y").hashCode(),
        mapOf("k" to 1, "j" to 2).hashCode(),
        (1 to "one").hashCode(),
        Triple(1, 'c', "t").hashCode(),
        Point(3, "p", listOf("q")).hashCode(),
    ).joinToString("|")
