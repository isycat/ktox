package conformance.iteratorremove.alistiteratorwalksbothwaysandchangesthelist

fun probe(): String {
    val xs = mutableListOf(1, 2, 3, 4)
    val it = xs.listIterator()
    var out = ""
    while (it.hasNext()) {
        val i = it.nextIndex()
        val v = it.next()
        when (v) {
            2 -> it.set(20)
            3 -> it.remove()
            4 -> it.add(5)
        }
        out += "$i:$v "
    }
    while (it.hasPrevious()) out += "" + it.previousIndex() + "<" + it.previous() + " "
    val from = listOf("a", "b", "c").listIterator(2)
    val tail = "" + from.next() + from.hasNext() + from.previous() + from.previous()
    val back = mutableListOf(1, 2, 3).listIterator(3)
    back.previous()
    back.remove()
    return out + xs + " " + tail + " " + back.nextIndex()
}
