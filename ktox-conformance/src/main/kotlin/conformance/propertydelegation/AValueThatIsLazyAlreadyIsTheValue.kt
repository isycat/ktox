package conformance.propertydelegation.avaluethatislazyalreadyisthevalue

var made = 0

fun make(tag: String): String {
    made += 1
    return tag + made
}

val seeded: String by lazyOf("x")

val counted by lazyOf(make("top"))

class Holder(tag: String) {
    val own: String by lazyOf(make(tag))
}

fun probe(): String {
    val before = made
    val local by lazyOf(make("local"))
    val holder = Holder("h")
    return seeded + "," + counted + counted + "," + before + "," + local + local + "," + holder.own + holder.own + "," + made
}
