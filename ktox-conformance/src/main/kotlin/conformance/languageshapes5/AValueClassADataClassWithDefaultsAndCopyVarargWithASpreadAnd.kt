package conformance.languageshapes5.avalueclassadataclasswithdefaultsandcopyvarargwithaspreadand

@JvmInline
value class Meters(val v: Double) {
    operator fun plus(o: Meters) = Meters(v + o.v)

    fun show() = "" + v + "m"
}

data class User(val name: String, val age: Int = 18, val tags: List<String> = emptyList())

fun sumAll(vararg xs: Int, scale: Int = 1): Int = xs.sum() * scale

fun label(first: String, second: String = "b", third: String = "c") = first + second + third

fun probe(): String {
    val u = User("ann")
    val older = u.copy(age = 30)
    val tagged = older.copy(tags = listOf("x"))
    val arr = intArrayOf(1, 2, 3)
    val d = Meters(1.5) + Meters(2.0)
    return u.toString() + "|" + older.age + tagged.tags.size + (u == User("ann", 18)) + "|" + sumAll(1, 2, 3) + sumAll(*arr, scale = 2) + sumAll() + "|" + label("a") + label("a", third = "z") + label(second = "q", first = "p") + "|" + d.show() + "," + d.v
}
