package conformance.stringsurface.replacefirstchar

fun probe(): String {
    return "kotlin".replaceFirstChar { it.uppercaseChar() } + "|" + "Kotlin".replaceFirstChar { it.lowercaseChar() } + "|" + "".replaceFirstChar { it.uppercaseChar() }
}
