package conformance.languageshapes3.aclasswithitsownequalshashcodeandtostringinsidecollections

class Money(val cents: Int, val cur: String) {
    override fun equals(other: Any?): Boolean = other is Money && other.cents == cents && other.cur == cur

    override fun hashCode(): Int = cents * 31 + cur.hashCode()

    override fun toString(): String = "" + cents + cur
}

fun probe(): String {
    val a = Money(5, "eur")
    val b = Money(5, "eur")
    val c = Money(7, "eur")
    val list = listOf(a, c)
    val set = setOf(a, b, c)
    return "" + (a == b) + (a == c) + (a != c) + "|" + (b in list) + list.indexOf(b) + "|" + set.size + "|" + listOf(a, b, c).distinct().size + "|" + a + "|" + (a.hashCode() == b.hashCode()) + "|" + mapOf(a to 1)[b]
}
