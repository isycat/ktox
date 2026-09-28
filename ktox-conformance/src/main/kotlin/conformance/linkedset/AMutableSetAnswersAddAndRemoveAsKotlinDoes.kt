package conformance.linkedset.amutablesetanswersaddandremoveaskotlindoes

fun probe(): String {
    val s = mutableSetOf<Int>()
    val firstAdd = s.add(5)
    val secondAdd = s.add(5)
    s.add(6)
    val removed = s.remove(5)
    val removedAgain = s.remove(5)
    s.add(4)
    s.add(6)
    var order = ""
    for (x in s) order = order + x + ","
    return "" + firstAdd + "|" + secondAdd + "|" + removed + "|" + removedAgain + "|" + s.size + "|" + order
}
