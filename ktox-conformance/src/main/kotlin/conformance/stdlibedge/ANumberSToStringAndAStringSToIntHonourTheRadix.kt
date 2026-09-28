package conformance.stdlibedge.anumberstostringandastringstointhonourtheradix

fun probe(): String {
    val hex = 255.toString(16) + "|" + 5.toString(2) + "|" + (-10).toString(16) + "|" + 3000000000L.toString(16) + "|" + 0.toString(36) + "|" + 35.toString(36)
    val parsed = "" + "ff".toInt(16) + "|" + "-1010".toInt(2) + "|" + "z".toIntOrNull(36) + "|" + "7fffffff".toLong(16) + "|" + "g".toIntOrNull(16) + "|" + "FF".toInt(16)
    val bad = try { 5.toString(40) } catch (e: IllegalArgumentException) { "iae" }
    val badParse = try { "12".toInt(1).toString() } catch (e: IllegalArgumentException) { "iae" }
    return "${hex}|${parsed}|${bad}|${badParse}"
}
