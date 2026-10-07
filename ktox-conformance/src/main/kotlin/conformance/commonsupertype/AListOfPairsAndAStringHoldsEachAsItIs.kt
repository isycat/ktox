package conformance.commonsupertype.alistofpairsandastringholdseachasitis

// A list of Pairs and a String is a list of their common supertype, which Kotlin infers (on the JVM, Serializable): it
// holds each value as what it is, and prints and checks each so.
fun probe(): String {
    val mixed = listOf(1 to 2, "x", 'c' to 'd')
    return mixed.joinToString(",") + "|" + mixed.size + "|" + (mixed[1] is String) + "|" + (mixed[0] is Pair<*, *>)
}
