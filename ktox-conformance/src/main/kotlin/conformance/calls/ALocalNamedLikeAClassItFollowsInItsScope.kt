package conformance.calls.alocalnamedlikeaclassitfollowsinitsscope

class block(val n: Int)

fun probe(): String {
    val made = block(3)
    val block = { "local" }
    return "" + made.n + "," + block()
}
