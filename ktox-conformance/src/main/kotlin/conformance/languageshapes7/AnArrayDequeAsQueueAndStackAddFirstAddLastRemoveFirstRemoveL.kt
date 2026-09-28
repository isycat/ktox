package conformance.languageshapes7.anarraydequeasqueueandstackaddfirstaddlastremovefirstremovel

fun probe(): String {
    val q = ArrayDeque<Int>()
    q.addLast(1)
    q.addLast(2)
    q.addFirst(0)
    val first = q.removeFirst()
    val last = q.removeLast()
    q.addLast(9)
    var walked = ""
    for (x in q) walked += x
    val stack = ArrayDeque<String>()
    stack.addLast("a")
    stack.addLast("b")
    val top = stack.last()
    val popped = stack.removeLast()
    return "" + first + last + "|" + walked + q.size + q.first() + q.last() + "|" + top + popped + stack.size + stack.isEmpty() + "|" + q.contains(9) + q.indexOf(9) + q.toList()
}
