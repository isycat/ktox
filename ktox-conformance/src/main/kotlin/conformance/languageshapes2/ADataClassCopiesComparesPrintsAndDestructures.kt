package conformance.languageshapes2.adataclasscopiescomparesprintsanddestructures

data class Item(val name: String, val qty: Int = 1)

fun probe(): String {
    val a = Item("pen")
    val b = a.copy(qty = 3)
    val (n, q) = b
    return "" + a + "|" + b + "|" + (a == Item("pen", 1)) + "|" + (a == b) + "|" + n + q + "|" + (a.hashCode() == Item("pen").hashCode())
}
