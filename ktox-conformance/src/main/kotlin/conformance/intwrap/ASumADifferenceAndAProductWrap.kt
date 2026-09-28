package conformance.intwrap.asumadifferenceandaproductwrap

fun probe(): String {
    val max = Int.MAX_VALUE
    val min = Int.MIN_VALUE
    val a = 100000
    return "${max + 1}|${min - 1}|${a * a}|${max * max}|${min * -1}|${2 + 3}"
}
