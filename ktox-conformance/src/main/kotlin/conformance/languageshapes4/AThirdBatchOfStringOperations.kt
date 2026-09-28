package conformance.languageshapes4.athirdbatchofstringoperations

fun probe(): String {
    val s = "key=value; other=42"
    val digits = s.filter { it.isDigit() }
    val parts = s.split("; ").map { it.substringBefore("=") to it.substringAfter("=") }
    val idx = "" + s.indexOf("=") + s.lastIndexOf("=") + s.indexOf("zz") + s.startsWith("key") + s.endsWith("42") + s.contains("other")
    val chars = "abcdef".chunked(2).joinToString("-") + "|" + "abcdef".windowed(3).joinToString(",") + "|" + "hello".toCharArray().reversed().joinToString("") + "|" + "a1b2".count { it.isLetter() }
    val padded = "7".padEnd(3, '.') + "|" + "x".padStart(3) + "|" + "Hello World".lowercase().replace(" ", "_") + "|" + "a,b;c".split(",", ";").size + "|" + "  ".isBlank() + "".isEmpty() + "|" + "abc".compareTo("abd").coerceIn(-1, 1)
    return digits + "|" + parts.joinToString(",") { it.first + ":" + it.second } + "|" + idx + "|" + chars + "|" + padded
}
