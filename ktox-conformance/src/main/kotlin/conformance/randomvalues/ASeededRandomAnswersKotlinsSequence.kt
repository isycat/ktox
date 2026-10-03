package conformance.randomvalues.aseededrandomanswerskotlinssequence

import kotlin.random.Random

// A Random made from a seed answers the sequence Kotlin's does for that seed, whatever the target: a program that
// seeds one to be repeatable is repeatable everywhere. An unseeded one answers within the bounds it is asked for.
fun probe(): String {
    val seeded = Random(42)
    val values =
        listOf(
            seeded.nextInt(),
            seeded.nextInt(100),
            seeded.nextInt(5, 10),
            seeded.nextLong(1000L),
            seeded.nextBoolean(),
            (seeded.nextDouble() * 1000).toInt(),
            (seeded.nextFloat() * 1000).toInt(),
            seeded.nextBits(4),
            seeded.nextBytes(3).toList(),
        )
    val shuffled = (1..6).toMutableList().also { it.shuffle(Random(7)) }
    val picked = listOf("a", "b", "c").random(Random(3)) + listOf(4, 5, 6).shuffled(Random(5))
    val unseeded = Random.nextDouble()
    // The default Random held as a Random is called as any Random is.
    val held: Random = Random
    val drawn = (1..20).map { held.nextInt(3, 5) }
    val empty =
        try {
            Random(1).nextInt(5, 5)
            "drawn"
        } catch (e: IllegalArgumentException) {
            e.message
        }
    return "" + values + shuffled + picked + (unseeded >= 0.0 && unseeded < 1.0) + (Random.nextInt(3, 4) == 3) +
        drawn.all { it in 3..4 } + listOf(1, 2, 3).shuffled(held).sorted() + empty
}
