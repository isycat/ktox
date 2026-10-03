package conformance.stringmembers.astringandabuilderanswertheirlessermembers

// A String's suffix, surrounding and blankness functions and its parse to Float, and a StringBuilder's edits and reads.
fun probe(): String {
    val sb = StringBuilder("hello world")
    sb.deleteRange(0, 6)
    sb.setCharAt(0, 'W')
    sb[1] = 'O'
    val blank: String? = "  "
    val none: String? = null
    return listOf(
        "testing".commonSuffixWith("running"),
        "[x]".removeSurrounding("[", "]"),
        "*y*".removeSurrounding("*"),
        "q".removeSurrounding("[", "]"),
        "a".isNotBlank(),
        " ".isNotBlank(),
        blank.isNullOrBlank(),
        none.isNullOrBlank(),
        "x".isNullOrBlank(),
        "1.5".toFloatOrNull(),
        "x".toFloatOrNull(),
        sb.toString(),
        sb.lastIndexOf("l"),
        sb.substring(1, 3),
        sb.isNotEmpty(),
        sb[2],
    ).joinToString("|")
}
