package conformance.implicititparameter.animplicititlambdaisacceptedbyafunctiontypedparameter

fun twice(block: (Int) -> Int): Int = block(1) + block(2)

inline fun each(xs: List<Int>, block: (Int) -> Unit) {
    for (x in xs) block(x)
}

fun probe(): String {
    var seen = 0
    each(listOf(4, 5)) { seen += it }
    val doubled = twice { it * 10 }
    return "$seen|$doubled"
}
