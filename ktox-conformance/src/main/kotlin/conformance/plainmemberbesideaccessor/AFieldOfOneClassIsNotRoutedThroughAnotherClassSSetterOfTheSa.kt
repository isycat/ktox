package conformance.plainmemberbesideaccessor.afieldofoneclassisnotroutedthroughanotherclassssetterofthesa

class H(var hp: Int)

class Tank {
    var stored: Int = 0
    var hp: Int
        get() = stored
        set(value) {
            stored = value
        }
}

fun probe(): String {
    val h = H(5)
    h.hp += 10
    h.hp++
    val read = h.hp
    val t = Tank()
    t.hp = 3
    t.hp += 4
    val via = h.let { r -> r.hp -= 1; r.hp }
    return "$read|${t.hp}|${t.stored}|$via"
}
