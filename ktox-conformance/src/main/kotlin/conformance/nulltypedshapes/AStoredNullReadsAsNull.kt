package conformance.nulltypedshapes.astorednullreadsasnull

fun probe(): String {
    val m = mapOf("a" to null, "b" to "x")
    return m.toString() + "|" + (m["a"] == null) + "|" + m["b"] + "|" + (m["a"] ?: "d") + "|" + (m["zz"] ?: "d") + "|" + m.containsKey("a")
}
