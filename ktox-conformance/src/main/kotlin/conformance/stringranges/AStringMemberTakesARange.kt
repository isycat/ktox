package conformance.stringranges.astringmembertakesarange

var calls = ""

fun text(): String {
    calls += "t"
    return "abcdefgh"
}

fun range(): IntRange {
    calls += "r"
    return 2..4
}

fun probe(): String {
    val s = "abcdefgh"
    val r = 1..3
    val from = 2
    val written = s.substring(1..2) + "," + s.substring(from until 5) + "," + s.substring(from..<4) + "," + s.slice(0..1)
    val valued = s.substring(r) + "," + s.slice(r) + "," + s.substring(range()) + "," + text().substring(range())
    return written + "|" + valued + "|" + calls
}
