package conformance.languageshapes.anenumanswersitsvaluesnamesordinalsandorder

enum class Color { RED, GREEN, BLUE }

fun probe(): String {
    var out = ""
    for (c in Color.values()) out += c.name + c.ordinal
    return out + "|" + Color.valueOf("GREEN").ordinal + "|" + (Color.BLUE > Color.RED) + "|" +
        Color.BLUE.compareTo(Color.RED) + "|" + (Color.GREEN <= Color.GREEN) + "|" + Color.values().size
}
