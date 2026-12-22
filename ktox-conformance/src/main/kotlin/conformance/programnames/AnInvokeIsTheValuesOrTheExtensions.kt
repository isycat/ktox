package conformance.programnames.aninvokeisthevaluesortheextensions

class Voice(
    val n: Int,
)

operator fun Voice.invoke(x: Int): String = "v" + n + x

class Ho(
    val v: Voice,
    val cb: (Int) -> String,
)

fun probe(): String {
    val h = Ho(Voice(1), { "c" + it })
    val v = h.v
    return h.v(3) + v(4) + h.cb(5) + h.cb.invoke(6)
}
