package conformance.languageshapes8.intbitfunctionscountonebitscountleadingzerobitscounttrailing

fun probe(): String {
    val xs = listOf(0, 1, -1, 255, -8, Int.MIN_VALUE, Int.MAX_VALUE, 0x12345678)
    val counts = xs.map { "" + it.countOneBits() + "/" + it.countLeadingZeroBits() + "/" + it.countTrailingZeroBits() }
    val takes = xs.map { "" + it.takeHighestOneBit() + "/" + it.takeLowestOneBit() }
    val rotations = listOf(0, 4, 31, 32, 36, -4).map { d -> "" + 0x12345678.rotateLeft(d) + "/" + (-8).rotateRight(d) }
    return counts.joinToString(",") + "|" + takes.joinToString(",") + "|" + rotations.joinToString(",")
}
