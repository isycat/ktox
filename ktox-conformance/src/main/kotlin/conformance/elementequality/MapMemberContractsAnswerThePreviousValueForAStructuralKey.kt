package conformance.elementequality.mapmembercontractsanswerthepreviousvalueforastructuralkey

data class P(val a: Int)

fun probe(): String {
    val m = mutableMapOf(P(1) to 1)
    val put = m.put(P(1), 2)
    val absent = m.putIfAbsent(P(1), 3)
    val cached = m.getOrPut(P(1)) { 9 }
    val removed = m.remove(P(1))
    return "$put/$absent/$cached/$removed/${m.size}"
}
