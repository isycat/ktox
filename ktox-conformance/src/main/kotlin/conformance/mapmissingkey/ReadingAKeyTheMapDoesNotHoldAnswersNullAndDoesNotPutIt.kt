package conformance.mapmissingkey.readingakeythemapdoesnotholdanswersnullanddoesnotputit

fun probe(): String {
    val ages = mutableMapOf<String, Int>()
    ages["ada"] = 36
    val missing = ages["alan"]
    val present = ages["ada"]
    val sizeAfterRead = ages.size
    return "" + missing + "|" + present + "|" + sizeAfterRead + "|" + (missing == null)
}
