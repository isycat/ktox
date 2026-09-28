package conformance.referencesemantics.nullablereferencesafecallandelvisanswerkotlinsvalues

class Dog(val name: String) {
    fun bark(): String = name + "!"
}
fun pick(real: Boolean): Dog? = if (real) Dog("Rex") else null
fun probe(): String {
    val some = pick(true)
    val none = pick(false)
    val a = some?.bark() ?: "quiet"
    val b = none?.bark() ?: "quiet"
    val c = none?.name ?: "-"
    return "$a,$b,$c,${none == null},${some != null}"
}
