package conformance.propertydelegation.amapbackedpropertythroughamapsubtypereadsandwritesthemap

class Holder<M : Map<String, String>>(m: M) {
    val name: String by m
}

class Writer<M : MutableMap<String, String>>(m: M) {
    var word: String by m
}

fun probe(): String {
    val w = Writer(mutableMapOf("word" to "w1"))
    w.word = "w2"
    return Holder(mapOf("name" to "n")).name + "/" + w.word
}
