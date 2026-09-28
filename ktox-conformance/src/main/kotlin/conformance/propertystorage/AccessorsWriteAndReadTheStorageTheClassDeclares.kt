package conformance.propertystorage.accessorswriteandreadthestoragetheclassdeclares

class B {
    var x: Int = 1
        set(value) {
            field = value * 2
        }
    var y: String = "a"
        get() = field + "?"
        set(value) {
            field = value + "!"
        }
    val z: Int = 7
        get() = field + 1
}

fun probe(): String {
    val b = B()
    val first = "" + b.x + "|" + b.y + "|" + b.z
    b.x = 5
    b.y = "q"
    return first + "|" + b.x + "|" + b.y
}
