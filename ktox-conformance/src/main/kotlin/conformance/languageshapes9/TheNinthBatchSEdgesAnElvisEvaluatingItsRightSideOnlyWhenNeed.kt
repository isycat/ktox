package conformance.languageshapes9.theninthbatchsedgesanelvisevaluatingitsrightsideonlywhenneed

enum class Dir { N, E, S, W }

var sideCalls = 0

fun side(): Int {
    sideCalls++
    return 5
}

fun probe(): String {
    val present: Int? = 3
    val a = present ?: side()
    val absent: Int? = null
    val b = absent ?: side()
    val cause = IllegalStateException("outer", IllegalArgumentException("inner")).cause?.message
    val found = listOf(1, 3, 5, 7).binarySearch { it.compareTo(5) }
    val missing = listOf(1, 3, 5, 7).binarySearch(4)
    val dirs = enumValues<Dir>().joinToString("")
    val set =
        buildSet {
            add(2)
            add(1)
            add(2)
        }
    val m = mutableMapOf("a" to 1)
    m += "b" to 2
    m += mapOf("c" to 3)
    m -= "a"
    val xs = mutableListOf(1, 2, 3, 4)
    xs -= 2
    xs -= listOf(3)
    xs += listOf(9, 8)
    val ranges = "" + (1..4) + " " + (10 downTo 1 step 3) + " " + (0 until 3) + " " + ('a'..'c') + " " + (1..10 step 4)
    val empty = (5..1).toString()
    return "" + a + b + sideCalls + "|" + cause + found + missing + dirs + set + "|" + m + xs + "|" + ranges + "|" + empty
}
