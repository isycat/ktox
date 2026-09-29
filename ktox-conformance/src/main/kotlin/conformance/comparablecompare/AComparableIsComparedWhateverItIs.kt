package conformance.comparablecompare.acomparableiscomparedwhateveritis

class Version(val n: Int) : Comparable<Version> {
    override fun compareTo(other: Version): Int = n - other.n

    override fun toString(): String = "v" + n
}

fun <T : Comparable<T>> larger(a: T, b: T): T = if (a.compareTo(b) > 0) a else b

fun <T : Comparable<T>> smaller(a: T, b: T): T = if (a < b) a else b

fun <T : Comparable<T>> ordered(a: T, b: T): String = "" + (a < b) + (a <= b) + (a > b) + (a >= b) + a.compareTo(b).coerceIn(-1, 1)

fun probe(): String =
    "" + larger(12, 3) + larger(3, 12) + larger("b", "a") + smaller(3, 12) + smaller(12, 3) + larger(2.5, 1.5) + smaller('a', 'b') +
        larger(Version(2), Version(1)) + smaller(Version(2), Version(1)) + (Version(1) < Version(2)) +
        ordered(1, 2) + ordered(2, 2) + ordered("b", "a") + ordered(Version(3), Version(1))
