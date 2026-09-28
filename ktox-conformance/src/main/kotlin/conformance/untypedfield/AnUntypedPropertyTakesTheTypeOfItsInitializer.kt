package conformance.untypedfield.anuntypedpropertytakesthetypeofitsinitializer

class Bag {
    val items = mutableListOf<Int>()
    val seen = mutableSetOf<String>()
    val counts = mutableMapOf<String, Int>()
    var total = 0
    val name = "bag"

    fun add(item: Int) {
        items.add(item)
        seen.add("" + item)
        counts[name] = items.size
        total = total + item
    }
}

fun probe(): String {
    val bag = Bag()
    bag.add(2)
    bag.add(3)
    bag.add(2)
    return "" + bag.items.size + "|" + bag.seen.size + "|" + bag.counts["bag"] + "|" + bag.total + "|" +
        bag.name
}
