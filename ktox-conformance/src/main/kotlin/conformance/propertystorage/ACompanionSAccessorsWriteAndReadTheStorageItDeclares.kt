package conformance.propertystorage.acompanionsaccessorswriteandreadthestorageitdeclares

class Host {
    companion object {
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
}

fun probe(): String {
    val first = "" + Host.x + "|" + Host.y + "|" + Host.z
    Host.x = 5
    Host.y = "q"
    return first + "|" + Host.x + "|" + Host.y
}
