package conformance.languageshapes2.atailrecursivefunction

tailrec fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)

fun probe(): String = "" + gcd(48, 18) + "|" + gcd(7, 13) + "|" + gcd(100, 75)
