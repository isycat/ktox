package conformance.collectiongaps.anelementistakenatrandom

import kotlin.random.Random

private val xs = listOf(3, 1, 2)

fun probe(): String {
    val shuffledInPlace = mutableListOf(3, 1, 2)
    shuffledInPlace.shuffle()
    return "" + (xs.random() in xs) + (xs.randomOrNull() != null) + emptyList<Int>().randomOrNull() + xs.shuffled().sorted() +
        shuffledInPlace.sorted() + setOf(1, 2).shuffled().sorted() + (setOf(5).random()) + Random.nextInt(1, 2) +
        (Random.nextInt(10) < 10)
}
