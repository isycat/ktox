package conformance.stringranges.astringiseditedbyarange

fun probe(): String {
    val s = "abcdefgh"
    val r = 1..3
    return s.replaceRange(1..2, "XY") + "," + s.removeRange(r) + "," + s.replaceRange(r, "-") + "," + s.removeRange(0 until 2)
}
