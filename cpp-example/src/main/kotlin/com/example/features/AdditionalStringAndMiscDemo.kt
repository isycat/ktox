package com.example.features

/**
 * Demonstrates additional string operations transpiled to C++:
 *   `.isBlank()`         → `ktox::is_blank(s)`
 *   `.isNotBlank()`      → `!ktox::is_blank(s)`
 *   `.padStart(n)`       → `ktox::pad_start(s, n)`
 *   `.padEnd(n)`         → `ktox::pad_end(s, n)`
 *   `.removePrefix(p)`   → `ktox::remove_prefix(s, p)`
 *   `.removeSuffix(p)`   → `ktox::remove_suffix(s, p)`
 *   `.repeat(n)`         → `ktox::str_repeat(s, n)`
 *   `.lines()`           → `ktox::split(s, "\\n")`
 *   `.contains(sub)`     → `ktox::contains(s, sub)` / `s.find(sub) != npos`
 *   `.substring(start)`  → `s.substr(start)`
 *   `.substring(s, e)`   → `s.substr(s, e-s)`
 *   `.indexOf(sub)`      → `s.find(sub)`
 *   `.reversed()`        → `std::string(s.rbegin(), s.rend())`
 *   `.toLong()`          → `std::stol(s)`
 *   `.trimStart()`       → `ktox::ltrim(s)`
 *   `.trimEnd()`         → `ktox::rtrim(s)`
 *   `Pair(a, b)`         → `std::make_pair(a, b)`
 *   `with(obj) { }`      → `ktox::with(obj, lambda)`
 */

fun demoIsBlank(): Boolean {
    val blank = "   "
    val nonBlank = "hello"
    return blank.isBlank() && nonBlank.isNotBlank()
}

fun demoPadStart(): String {
    val n = "42"
    return n.padStart(5, '0')
}

fun demoPadEnd(): String {
    val s = "hi"
    return s.padEnd(6, '-')
}

fun demoRemovePrefixSuffix(): String {
    val s = "<<hello>>"
    val noPrefix = s.removePrefix("<<")
    return noPrefix.removeSuffix(">>")
}

fun demoRepeatString(): String {
    val s = "ab"
    return s.repeat(3)
}

fun demoLines(): Int {
    val text = "line1\nline2\nline3"
    val lines = text.lines()
    return lines.size
}

fun demoContains(): Boolean {
    val s = "Hello, World!"
    return s.contains("World") && !s.contains("Kotlin")
}

fun demoSubstring(): String {
    val s = "Hello, World!"
    return s.substring(7, 12)
}

fun demoIndexOf(): Int {
    val s = "abcdefg"
    return s.indexOf("cde")
}

fun demoReversedString(): String {
    val s = "kotlin"
    return s.reversed()
}

fun demoTrimStartEnd(): String {
    val s = "   hello   "
    val left = s.trimStart()
    val right = left.trimEnd()
    return right
}

fun demoPair(): Int {
    val p = Pair(10, 20)
    return p.first + p.second
}

fun demoWith(): Int {
    val result =
        with(42) {
            this * 2
        }
    return result
}
