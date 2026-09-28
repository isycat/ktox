package conformance.languageshapes.astringbuilderappendsinsertsreversesandclears

fun probe(): String {
    val sb = StringBuilder()
    sb.append("a").append(1)
    sb.insert(0, "<")
    sb.append(true)
    val text = sb.toString()
    val reversed = StringBuilder("xy").reverse().toString()
    return text + "|" + sb.length + "|" + sb.isEmpty() + "|" + reversed + "|" + sb.clear().isEmpty()
}
