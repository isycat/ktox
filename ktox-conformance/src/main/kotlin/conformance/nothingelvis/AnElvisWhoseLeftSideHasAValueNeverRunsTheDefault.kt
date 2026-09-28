package conformance.nothingelvis.anelviswhoseleftsidehasavalueneverrunsthedefault

fun probe(): String {
    val present: Int? = 7
    val v: Int = present ?: error("no value")
    return "" + v
}
