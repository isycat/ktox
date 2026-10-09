package conformance.bitfunctions.thebitfunctionsofanintandalonganswerwhatkotlinanswers

// An Int's bit counts, rotations and single bits, and a Long's bitwise operators and shifts, as Kotlin answers them.
fun probe(): String =
    listOf(
        12.countLeadingZeroBits(), 12.countOneBits(), 12.countTrailingZeroBits(), (-1).countOneBits(), 0.countTrailingZeroBits(),
        12.rotateLeft(3), 12.rotateRight(3), (-8).rotateRight(1), 12.takeHighestOneBit(), 12.takeLowestOneBit(), 0.takeHighestOneBit(),
        (-1).takeHighestOneBit(), Int.MIN_VALUE.takeLowestOneBit(), (-1).rotateLeft(1), (-1).rotateRight(1), 9.takeHighestOneBit(),
    ).joinToString(",") + "|" +
        listOf(
            12L and 10L, 12L or 3L, 12L xor 10L, 1000L shr 3, (-1000L) shr 3, 1000L ushr 3,
            (1L shl 40) or 5L, (1L shl 40) and (3L shl 39), (1L shl 45) xor (1L shl 44),
        ).joinToString(",")
