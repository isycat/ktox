package conformance.sizedfactory.asizedprimitivearrayisfilledwithitselementdefault

fun probe(): String {
    val ints = IntArray(3)
    val flags = BooleanArray(2)
    val doubles = DoubleArray(1)
    return "" + ints[2] + ints.size + "," + flags[1] + flags.size + "," + (doubles[0] == 0.0)
}
