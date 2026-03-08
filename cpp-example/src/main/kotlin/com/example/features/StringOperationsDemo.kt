package com.example.features

/**
 * Demonstrates Kotlin String method transpilation to C++:
 *   `.length`        → `.size()`
 *   `.uppercase()`   → `ktox::to_upper(s)`
 *   `.lowercase()`   → `ktox::to_lower(s)`
 *   `.trim()`        → `ktox::trim(s)`
 *   `.startsWith(p)` → `ktox::starts_with(s, p)`
 *   `.endsWith(p)`   → `ktox::ends_with(s, p)`
 *   `.replace(o, n)` → `ktox::replace_all(s, o, n)`
 *   `.split(d)`      → `ktox::split(s, d)`
 *   `.toInt()`       → `std::stoi(s)`
 *   `.toDouble()`    → `std::stod(s)`
 */

fun demoStringLength(): Int {
    val greeting = "Hello, World!"
    return greeting.length
}

fun demoCaseConversion(): String {
    val word = "Kotlin"
    val upper = word.uppercase()
    val lower = word.lowercase()
    return upper + " " + lower
}

fun demoStringTrim(): String {
    val padded = "   hello   "
    return padded.trim()
}

fun demoStringChecks(): Boolean {
    val url = "https://example.com"
    val isHttps = url.startsWith("https")
    val hasDotCom = url.endsWith(".com")
    return isHttps && hasDotCom
}

fun demoStringReplace(): String {
    val original = "Hello World"
    return original.replace("World", "C++")
}

fun demoStringSplit(): Int {
    val csv = "alpha,beta,gamma,delta"
    val parts = csv.split(",")
    return parts.size
}

fun demoStringParsing(): Int {
    val numberStr = "42"
    return numberStr.toInt()
}
