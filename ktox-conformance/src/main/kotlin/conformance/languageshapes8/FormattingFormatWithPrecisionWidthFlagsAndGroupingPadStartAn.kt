package conformance.languageshapes8.formattingformatwithprecisionwidthflagsandgroupingpadstartan

fun probe(): String {
    val a = "%.2f".format(3.14159)
    val b = String.format("%5d|%-5s|%05d", 42, "ab", 7)
    val c = "7".padStart(3, '0') + "x".padEnd(3, '.')
    val d = "%x %o %s %b".format(255, 8, "s", true)
    val e = "%,d".format(1234567)
    val f = 3.0.toString() + " " + 2.5f.toString() + " " + 1e10.toString() + " " + 0.1.toString() + " " + 100.0.toString()
    val g = "%08.3f".format(-3.5) + "|" + "%+d".format(5)
    return a + "|" + b + "|" + c + "|" + d + "|" + e + "|" + f + "|" + g
}
