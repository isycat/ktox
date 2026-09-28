package conformance.languageshapes9.valueclassesisandasonananyawhenovervalueclassesequalityaseta

@JvmInline
value class Meters(val v: Int)

@JvmInline
value class Label(val text: String)

fun describeUnit(x: Any): String =
    when (x) {
        is Meters -> "m" + x.v
        is Label -> "l" + x.text
        else -> "?"
    }

fun doubled(m: Meters): Meters = Meters(m.v * 2)

fun probe(): String {
    val a = Meters(3)
    val same = a == Meters(3)
    val distinct = setOf(Meters(1), Meters(1), Meters(2)).size
    val lookup = mapOf(Label("k") to 1)[Label("k")]
    val described = listOf<Any>(Meters(5), Label("x"), 2.5).joinToString(",") { describeUnit(it) }
    val notMeters = (2.5 as Any) as? Meters
    val twice = doubled(a).v
    val sum = listOf(Meters(1), Meters(2)).sumOf { it.v }
    return "" + same + distinct + lookup + "|" + described + "|" + notMeters + "|" + twice + sum + Label("z").text.length
}
