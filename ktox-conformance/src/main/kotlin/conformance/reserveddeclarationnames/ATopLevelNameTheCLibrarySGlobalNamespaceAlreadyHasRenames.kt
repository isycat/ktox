package conformance.reserveddeclarationnames.atoplevelnametheclibrarysglobalnamespacealreadyhasrenames

val log = 3
val time = 7
val exp = 2
val rand = 5
var remove = 1
fun exit(n: Int): Int = n + log
fun abs(n: Int): Int = n * 2

fun probe(): String {
    remove = remove + 1
    val time = 9
    return "${log}|${time}|${exp}|${rand}|${remove}|${exit(1)}|${abs(-4)}"
}
