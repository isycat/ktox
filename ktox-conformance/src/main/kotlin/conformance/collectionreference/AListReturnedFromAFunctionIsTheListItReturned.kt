package conformance.collectionreference.alistreturnedfromafunctionisthelistitreturned

class Bag {
    val items: MutableList<Int> = mutableListOf()
}

fun itemsOf(bag: Bag): MutableList<Int> = bag.items

fun probe(): String {
    val bag = Bag()
    itemsOf(bag).add(1)
    return "" + bag.items.size
}
