package conformance.randomvalues.thedefaultrandomanswerswithinitsbounds

import kotlin.random.Random

// The default Random answers every kind of value within the bounds it is asked for, and shuffles a list into an
// order of the same elements.
fun probe(): String {
    val ints = (1..50).map { Random.nextInt(3, 7) }
    val longs = (1..50).map { Random.nextLong(5L) }
    val doubles = (1..50).map { Random.nextDouble() }
    val shuffled = (1..6).toMutableList().also { it.shuffle() }
    return listOf(
        ints.all { it in 3..6 },
        Random.nextInt(10) in 0..9,
        Random.nextInt().let { it >= Int.MIN_VALUE && it <= Int.MAX_VALUE },
        Random.nextLong().let { it == it },
        longs.all { it in 0L..4L },
        doubles.all { it >= 0.0 && it < 1.0 },
        Random.nextFloat().let { it >= 0f && it < 1f },
        Random.nextBits(4) in 0..15,
        Random.nextBytes(3).size,
        Random.nextBoolean() || true,
        shuffled.sorted(),
        listOf(4, 5).random() in 4..5,
        listOf(1, 2, 3).shuffled().sorted(),
    ).joinToString("|")
}
