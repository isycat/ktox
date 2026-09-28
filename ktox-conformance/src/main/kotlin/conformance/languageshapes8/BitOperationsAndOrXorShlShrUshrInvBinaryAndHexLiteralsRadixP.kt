package conformance.languageshapes8.bitoperationsandorxorshlshrushrinvbinaryandhexliteralsradixp

fun probe(): String {
    val a = 0b1011 and 0b0110
    val b = 0b1011 or 0b0100
    val c = 5 xor 3
    val d = 1 shl 10
    val e = -16 shr 2
    val f = -16 ushr 28
    val g = 0xFF.inv()
    val h = 255.toString(2)
    val i = "1010".toInt(2)
    val k = (0 until 8).count { (0b10110101 shr it) and 1 == 1 }
    val l = 0x7FFFFFFF + 1
    val m = 1L shl 40
    val n = 255.countOneBits()
    return "" + a + "," + b + "," + c + "," + d + "," + e + "," + f + "," + g + "," + h + "," + i + "," + k + "," + l + "," + m + "," + n
}
