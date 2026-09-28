package conformance.languageshapes9.nullabilitysafecallchainsletwithelvisthrowingnperequirenotnu

class Node(val value: Int, val next: Node?)

fun depth(n: Node?): Int = n?.next?.let { 1 + depth(it) } ?: 0

fun probe(): String {
    val chain = Node(1, Node(2, Node(3, null)))
    val third = chain.next?.next?.value
    val missing = chain.next?.next?.next?.value
    val d = depth(chain)
    val npe =
        try {
            missing!!
            "no"
        } catch (e: NullPointerException) {
            "npe"
        }
    val req =
        try {
            requireNotNull(missing) { "needed" }
            "no"
        } catch (e: IllegalArgumentException) {
            e.message
        }
    val chk =
        try {
            checkNotNull(missing)
            "no"
        } catch (e: IllegalStateException) {
            "chk"
        }
    val flag: Boolean? = null
    val t = flag == true
    val f = flag != false
    val any: Any? = "str"
    val len = (any as? String)?.length ?: -1
    val num = (any as? Int)?.plus(1) ?: -1
    val fallback = missing ?: run { "ran" }
    return "" + third + missing + d + npe + req + chk + t + f + len + num + fallback
}
