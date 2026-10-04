package conformance.bitfunctions.alongsbitcountssinglebitsandrotationsanswerkotlins

import kotlin.math.sign

// A Long's bit counts, single bits and rotations - and an Int's at its edges - answer what Kotlin answers, for every
// Long whose answer a double holds exactly.
fun probe(): String =
    listOf(
        listOf(0, 1, 6, -1, Int.MIN_VALUE, 0x00F0).map { it.countLeadingZeroBits() },
        listOf(0, 1, 6, -1, Int.MIN_VALUE, 0x00F0).map { it.countOneBits() },
        listOf(0, 1, 6, -1, Int.MIN_VALUE, 0x00F0).map { it.countTrailingZeroBits() },
        listOf(1.rotateLeft(1), 1.rotateLeft(31), Int.MIN_VALUE.rotateLeft(1), 6.rotateRight(1), 1.rotateRight(1)),
        listOf(0, 1, 6, -1, Int.MIN_VALUE, 0x00F0).map { it.takeHighestOneBit() },
        listOf(0, 1, 6, -1, Int.MIN_VALUE, 0x00F0).map { it.takeLowestOneBit() },
        listOf(-5, 0, 7).map { it.sign },
        listOf(0L, 5L, -1L, 6L, 1L shl 40, 1L shl 62, 0xF0L).map { it.countOneBits() },
        listOf(0L, 5L, -1L, 6L, 1L shl 40, 1L shl 62, 0xF0L).map { it.countLeadingZeroBits() },
        listOf(0L, 5L, -1L, 6L, 1L shl 40, 1L shl 62, 0xF0L).map { it.countTrailingZeroBits() },
        listOf(0L, 5L, 6L, 1L shl 40, 1L shl 52, 0xF0L).map { it.takeHighestOneBit() },
        listOf(0L, 5L, -4L, 6L, 1L shl 40, 1L shl 52, 0xF0L).map { it.takeLowestOneBit() },
        listOf(1L.rotateLeft(1), 6L.rotateRight(1), (1L shl 40).rotateLeft(8), (1L shl 33).rotateRight(2), 3L.rotateLeft(31)),
        listOf(Double.NaN.isNaN(), 1.0.isInfinite(), (1.0 / 0.0).isFinite(), 2.5.isFinite()),
        listOf((-7).mod(3), 7.mod(-3), (-7L).mod(3L)),
    ).joinToString("|")
