package conformance.seededrandom.aseededlongissixtyfourbits

import kotlin.random.Random

// `nextLong()` without bounds draws all 64 bits from the generator: the same seed draws the same Long, and the draw
// is what the JVM's generator draws.
fun probe(): String {
    val a = Random(11).nextLong()
    val b = Random(11).nextLong()
    return listOf(a, a == b, Random(11).nextLong() == Random(12).nextLong()).toString()
}
