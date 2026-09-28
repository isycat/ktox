package conformance.referencesemantics.thisescapingasavaluekeepsidentityanddispatch

open class Node(var hits: Int) {
    fun me(): Node = this
    open fun kind(): String = "node"
}
class Leaf : Node(0) {
    override fun kind(): String = "leaf"
}
fun probe(): String {
    val leaf = Leaf()
    val viaThis = leaf.me()
    viaThis.hits = 7
    return "${leaf.hits},${viaThis.kind()},${viaThis === leaf}"
}
