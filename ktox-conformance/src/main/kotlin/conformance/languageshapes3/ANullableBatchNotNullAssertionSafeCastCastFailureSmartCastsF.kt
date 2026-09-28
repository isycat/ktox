package conformance.languageshapes3.anullablebatchnotnullassertionsafecastcastfailuresmartcastsf

class Node(val v: Int, val next: Node? = null)

fun probe(): String {
    val n = Node(1, Node(2))
    val s: String? = null
    val t: String? = "hi"
    val o: Any = "hi"
    val npe =
        try {
            s!!.length
        } catch (e: NullPointerException) {
            -1
        }
    val cast = (o as? Int) ?: -2
    val bad =
        try {
            o as Int
            0
        } catch (e: ClassCastException) {
            -3
        }
    var v: String? = null
    val len = if (v != null) v.length else 0
    v = "abc"
    val len2 = if (v != null) v.length else 0
    val chain = n.next?.next?.v ?: n.next?.v ?: 0
    val words = listOf("a", null, "bcd").filterNotNull().joinToString("")
    val lens = listOf("a", null, "bcd").mapNotNull { it?.length }.sum()
    val tk = 5.takeIf { it > 3 }?.let { it * 2 } ?: 0
    return "" + npe + cast + bad + len + len2 + chain + "|" + words + lens + tk + "|" + (t?.uppercase() ?: "none") + (s?.uppercase() ?: "none")
}
