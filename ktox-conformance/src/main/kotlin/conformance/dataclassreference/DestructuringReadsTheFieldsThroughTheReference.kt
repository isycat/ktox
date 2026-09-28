package conformance.dataclassreference.destructuringreadsthefieldsthroughthereference

data class Pair2(val first: Int, val second: String)
fun probe(): String {
    val p = Pair2(7, "seven")
    val (n, s) = p
    return "$n=$s"
}
