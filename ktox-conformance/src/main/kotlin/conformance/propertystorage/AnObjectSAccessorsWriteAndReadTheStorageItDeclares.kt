package conformance.propertystorage.anobjectsaccessorswriteandreadthestorageitdeclares

object Cfg {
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
    val first = "" + Cfg.x + "|" + Cfg.y + "|" + Cfg.z
    Cfg.x = 5
    Cfg.y = "q"
    return first + "|" + Cfg.x + "|" + Cfg.y
}
