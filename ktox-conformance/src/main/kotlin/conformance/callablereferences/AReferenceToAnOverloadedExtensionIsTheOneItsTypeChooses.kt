package conformance.callablereferences.areferencetoanoverloadedextensionistheoneitstypechooses

class Speaker(
    val name: String,
)

fun Speaker.says(text: String): String = name + ":" + text

fun Speaker.says(count: Int): String = name + "#" + count

fun String.times2(by: String): String = this + by + this

fun String.times2(by: Int): String = this + (by * 2)

fun probe(): String {
    val a = Speaker("a")
    val words = listOf("x", "y").map(a::says)
    val counts = listOf(1, 2).map(a::says)
    return (words + counts + listOf("p").map("s"::times2) + listOf(3).map("s"::times2)).joinToString(",")
}
