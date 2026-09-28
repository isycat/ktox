package conformance.languageshapes7.stringbuilderappendinsertdeleteatreversesetlengthclearindexo

fun probe(): String {
    val sb = StringBuilder()
    sb.append("hello")
    sb.append(' ')
    sb.append(42)
    sb.insert(0, ">")
    sb.append(true)
    val len = sb.length
    sb.deleteAt(0)
    sb.reverse()
    val reversed = sb.toString()
    sb.reverse()
    sb.setLength(5)
    val cut = sb.toString()
    sb.clear()
    sb.append("x")
    val built =
        buildString {
            for (i in 1..3) {
                append(i)
                if (i < 3) append(",")
            }
            appendLine()
            append("end")
        }
    return "" + len + "|" + reversed + "|" + cut + "|" + sb + sb.length + "|" + built.replace("\n", "/") + "|" + sb.indexOf("x") + StringBuilder("ab").append("c").insert(1, "-")
}
