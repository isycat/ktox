package conformance.iteratorremove.aniteratorremovesfromthecollectionitwalks

fun probe(): String {
    val ms: MutableCollection<Int> = mutableSetOf(3, 1, 2)
    val it = ms.iterator()
    while (it.hasNext()) if (it.next() == 1) it.remove()
    val list = mutableListOf(1, 2, 3, 4)
    val li = list.iterator()
    while (li.hasNext()) if (li.next() % 2 == 0) li.remove()
    val set = mutableSetOf("a", "b", "c")
    val si = set.iterator()
    si.next()
    si.remove()
    val map = mutableMapOf(1 to "x", 2 to "y")
    val mi = map.iterator()
    while (mi.hasNext()) if (mi.next().key == 1) mi.remove()
    val walked = mutableListOf<Int>()
    val ri = ms.iterator()
    while (ri.hasNext()) walked += ri.next()
    val held: MutableIterable<Int> = mutableListOf(5, 6, 7)
    val hi = held.iterator()
    hi.next()
    hi.remove()
    return "" + ms + list + set + map + walked + held
}
