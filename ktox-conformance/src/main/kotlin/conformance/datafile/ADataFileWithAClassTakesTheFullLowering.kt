@file:KtoxDataFile

package conformance.datafile.adatafilewithaclasstakesthefulllowering

import com.isycat.ktox.annotations.KtoxDataFile

// A data file that also declares a class beside its table, or branches, is more than declarative data: it takes the
// full lowering, and answers as any file does - save a number's width, which no shape says (a whole Double is not
// written).
class Row(val name: String, val weight: Double, val tags: List<String> = emptyList()) {
    fun label(): String = if (tags.isEmpty()) name else "$name [${tags.joinToString("|")}]"
}

private fun rows(m: MutableMap<String, Row>) {
    m["one"] = Row(weight = 6.9, name = "Bulbasaur")
    m["two"] = Row("Ivysaur", 13.5, listOf("grass", "poison"))
}

fun probe(): String {
    val m = mutableMapOf<String, Row>()
    rows(m)
    return m.values.map { it.label() + "=" + it.weight }.sorted().toString()
}
