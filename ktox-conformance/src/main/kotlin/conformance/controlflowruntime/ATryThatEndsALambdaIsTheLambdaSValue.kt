package conformance.controlflowruntime.atrythatendsalambdaisthelambdasvalue

var trail = ""

fun doubled(n: Int): Int = listOf(n).map { x ->
    try {
        if (x < 0) throw IllegalStateException("negative")
        x * 2
    } catch (e: IllegalStateException) {
        0
    }
}.first()

fun guarded(s: String): String = run {
    try {
        if (s.isEmpty()) throw IllegalArgumentException("empty")
        "ok:$s"
    } catch (e: IllegalArgumentException) {
        "caught:$s"
    } finally {
        trail += "f"
    }
}

fun probe(): String {
    val a = doubled(3)
    val b = doubled(-1)
    val c = guarded("x")
    val d = guarded("")
    val t = trail
    return "$a:$b:$c:$d:$t"
}
