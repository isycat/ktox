package conformance.seededrandom.aseededrandomshufflesinplace

import kotlin.random.Random

// `MutableList.shuffle(random)` reorders the list in place by the generator it is handed: two lists shuffled by two
// generators of one seed come out alike, and the elements are all still there.
fun probe(): String {
    val xs = mutableListOf(1, 2, 3, 4, 5, 6, 7, 8)
    xs.shuffle(Random(3))
    val ys = (1..8).toMutableList()
    ys.shuffle(Random(3))
    val words = mutableListOf("a", "b", "c", "d")
    words.shuffle(Random(99))
    return listOf(xs, xs == ys, xs.sorted() == (1..8).toList(), words, words.sorted()).toString()
}
