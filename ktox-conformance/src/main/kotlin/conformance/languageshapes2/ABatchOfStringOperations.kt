package conformance.languageshapes2.abatchofstringoperations

fun probe(): String {
    val s = "  Hello, World  "
    val t = s.trim()
    return t.padStart(14, '.') + "|" + t.padEnd(14, '-') + "|" + t.split(", ").joinToString("+") + "|" + t.replace("l", "L") + "|" +
        t.startsWith("He") + t.endsWith("d") + "|" + t.substringBefore(",") + "|" + t.substringAfter(", ") + "|" + "ab".repeat(3) + "|" +
        t.uppercase() + "|" + t.lowercase() + "|" + t.indexOf("World") + "|" + t.contains("lo,") + "|" + "a,b,,c".split(",").size + "|" +
        "line1\nline2".lines().size + "|" + t.reversed() + "|" + t.take(3) + t.drop(12) + "|" + t.first() + t.last() + "|" + "x".compareTo("y")
}
