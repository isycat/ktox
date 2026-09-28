package conformance.languageshapes7.scopefunctionchainslettakeiftakeunlessapplyalsorunwithelvisw

fun probe(): String {
    val text: String? = "value"
    val none: String? = null
    val a = text?.let { it.uppercase() } ?: "-"
    val b = none?.let { it.uppercase() } ?: "-"
    val c = text?.takeIf { it.length > 3 }?.length ?: 0
    val d = text?.takeUnless { it.startsWith("v") } ?: "skip"
    val list = mutableListOf<Int>().apply { add(1); add(2) }.also { it.add(3) }
    val e = list.run { size * 10 + first() }
    val f = with(StringBuilder()) { append("w"); append(list.size); toString() }
    val g = none.let { it ?: "n" }.also { }
    val h = text!!.length
    val i = (text ?: return "early").length
    return a + b + "|" + c + d + "|" + list + e + "|" + f + g + h + i + "|" + text.let { s -> s.length }.takeIf { it > 3 }
}
