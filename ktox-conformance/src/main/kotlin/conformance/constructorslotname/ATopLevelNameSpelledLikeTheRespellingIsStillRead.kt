package conformance.constructorslotname.atoplevelnamespelledliketherespellingisstillread

val then_ = 9

class E(val then: Int) {
    val s = then_ * 10 + then
}

fun probe(): String = "" + E(1).s + "," + E(1).then
