package conformance.languageshapes2.hashcodeanswersjavasvalues

data class Hashed(val name: String, val qty: Int)

fun probe(): String =
    "" + "pen".hashCode() + "|" + 42.hashCode() + "|" + true.hashCode() + "|" + 'x'.hashCode() + "|" + 12345678901L.hashCode() + "|" +
        2.5.hashCode() + "|" + listOf(1, 2).hashCode() + "|" + Hashed("pen", 3).hashCode() + "|" + (1 to "a").hashCode() + "|" +
        setOf(3, 4).hashCode() + "|" + mapOf("k" to 1).hashCode() + "|" + (Hashed("a", 1).hashCode() == Hashed("a", 1).hashCode())
