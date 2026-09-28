package conformance.dataclassreference.copyanswersanindependentobject

data class Box(var n: Int)
fun probe(): String {
    val original = Box(1)
    val copied = original.copy()
    copied.n = 99
    return "${original.n},${copied.n},${original === copied},${original == copied}"
}
