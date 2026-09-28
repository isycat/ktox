package conformance.collectionreference.alistreadoutofafieldisthefieldslist

class Bag {
    val items: MutableList<Int> = mutableListOf()
}

fun probe(): String {
    val bag = Bag()
    val items = bag.items
    items.add(1)
    return "" + bag.items.size
}
