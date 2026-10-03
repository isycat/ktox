package conformance.compoundoperators.asafeoreffectfulreceiverspropertytakeswhattheoperatoranswers

// A compound assignment through a safe call, or to a property with accessors of an effectful receiver, assigns what
// the operator answers, skips a null and reads its receiver once.
class Bag(var items: List<String>, var label: String)

class Shelf {
    var stored: List<String> = emptyList()
    var items: List<String>
        get() = stored
        set(value) {
            stored = value
        }
    var label: String = "shelf"
        set(value) {
            field = value.uppercase()
        }
}

var picks = 0
val shared = Shelf()

fun pick(): Shelf {
    picks += 1
    return shared
}

fun probe(): String {
    val more = listOf("y", "z")
    val suffix = "!"
    val bag: Bag? = Bag(listOf("a"), "bag")
    val none: Bag? = null
    bag?.items += "b"
    bag?.items += more
    bag?.label += suffix
    none?.items += "b"
    none?.label += suffix
    val shelf: Shelf? = Shelf()
    shelf?.items += "c"
    shelf?.items += more
    shelf?.label += suffix
    pick().items += "d"
    pick().items -= "d"
    pick().items += more
    pick().label += suffix
    return listOf(bag?.items, bag?.label, none?.items, shelf?.items, shelf?.label, shared.items, shared.label, picks)
        .joinToString("|")
}
