package conformance.comparablecompare.avalueiscomparedthroughcomparableitself

class Version(val n: Int) : Comparable<Version> {
    override fun compareTo(other: Version): Int = n - other.n
}

fun atLeast(low: Comparable<Version>, value: Version): Boolean = low <= value

fun against(low: Comparable<Int>, value: Int): Int = low.compareTo(value).coerceIn(-1, 1)

fun probe(): String =
    "" + atLeast(Version(1), Version(2)) + atLeast(Version(3), Version(2)) + against(1, 2) + against(2, 2) + against(3, 2)
