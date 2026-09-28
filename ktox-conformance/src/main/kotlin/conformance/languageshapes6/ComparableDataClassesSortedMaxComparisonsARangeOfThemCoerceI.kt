package conformance.languageshapes6.comparabledataclassessortedmaxcomparisonsarangeofthemcoercei

data class Version(val major: Int, val minor: Int) : Comparable<Version> {
    override fun compareTo(other: Version): Int = compareValuesBy(this, other, { it.major }, { it.minor })
    override fun toString(): String = "" + major + "." + minor
}

fun probe(): String {
    val vs = listOf(Version(1, 2), Version(0, 9), Version(1, 0))
    val sorted = vs.sorted()
    val desc = vs.sortedDescending()
    val mx = vs.max()
    val mn = vs.minOrNull()
    val cmp = Version(1, 0) < Version(1, 2)
    val between = Version(1, 1) in Version(1, 0)..Version(1, 2)
    val clamped = 15.coerceIn(1, 10)
    val biggest = maxOf(Version(2, 0), Version(1, 9))
    return "" + sorted + "|" + desc + "|" + mx + mn + "|" + cmp + between + "|" + clamped + biggest + "|" + vs.sortedWith(compareBy({ it.minor }, { it.major }))
}
