package conformance.randomvalues.randomdefaultisthedefaultrandom

import kotlin.random.Random

// `Random.Default` is the default Random, called on or held as a value, as the bare `Random` is.
fun probe(): String {
    val viaDefault: Random = Random.Default
    return listOf(
        Random.Default.nextInt(3) in 0..2,
        viaDefault.nextInt(5, 6),
        Random.Default.nextBoolean() || true,
        listOf(1, 2).shuffled(Random.Default).sorted(),
    ).joinToString("|")
}
