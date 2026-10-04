package conformance.sequenceloops.aforloopwalksasequence

// A for loop walks a sequence however it was made - from a list, generated, mapped and held as a Sequence - and
// a generated one only as far as the loop goes: its seed is asked for at the first pull, each next value at its own.
fun probe(): String {
    val seen = mutableListOf<String>()
    var total = 0
    for (x in listOf(1, 2, 3).asSequence()) total += x
    for (x in generateSequence(1) { it * 2 }.take(4)) seen.add("g$x")
    val held: Sequence<Int> = sequenceOf(7, 8).map { it * 10 }
    for (x in held) seen.add("h$x")
    var pulled = 0
    val lazy = generateSequence(0) { pulled++; it + 1 }
    for (x in lazy) {
        if (x == 3) break
    }
    var made = 0
    val taken = generateSequence(1) { made++; it * 2 }.take(4).toList()
    var seeds = 0
    val iterator = generateSequence({ seeds++; 5 }) { it + 1 }.iterator()
    val before = seeds
    val first = iterator.next()
    return "$total|$seen|$pulled|$taken/$made|$before/$first/$seeds"
}
