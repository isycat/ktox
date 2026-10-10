@file:KtoxDataFile

package conformance.datafile.adatafilebuildsitstablesbyshape

import com.isycat.ktox.annotations.KtoxDataFile

// A data file (`@file:KtoxDataFile`) is declarative data the frontend never analyzes: its tables are built by the shape
// of what is written - constructor calls with named arguments in any order, pairs, collection literals, numbers of
// every width and sign, strings with escapes - and read back as the JVM reads them.
private fun entries(m: MutableMap<String, Pair<Int, List<Double>>>) {
    m["alpha"] = Pair(second = listOf(1.5, -2.25, 0.125), first = 1) // named arguments out of order
    m["beta"] = 7 to listOf(0.1, 0.25)
    m["gamma\tdelta"] = -3 to emptyList()
}

private fun scales(m: MutableMap<String, Float>) {
    m["small"] = 0.77778f
    m["one"] = 1f
    m["large"] = 1.22222f
}

private val table: Map<String, Pair<Int, List<Double>>> =
    mutableMapOf<String, Pair<Int, List<Double>>>().also { entries(it) }

private val names: Set<String> = setOf("b", "a", "b", "c")

fun probe(): String {
    val scaled = mutableMapOf<String, Float>()
    scales(scaled)
    val small = scaled["small"]!!
    return listOf(
        table["alpha"],
        table["beta"]?.second,
        table["gamma\tdelta"],
        small > 0.77f && small < 0.78f,
        scaled["one"] == 1f,
        scaled["large"]!!.toDouble() > 1.2222,
        names,
        table.keys.sorted(),
    ).toString()
}
