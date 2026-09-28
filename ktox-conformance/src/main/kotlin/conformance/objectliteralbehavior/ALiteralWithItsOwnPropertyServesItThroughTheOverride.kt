package conformance.objectliteralbehavior.aliteralwithitsownpropertyservesitthroughtheoverride

interface Tagger {
    fun tag(): String
}
fun probe(): String {
    val t = object : Tagger {
        val prefix: String = "id-"
        override fun tag(): String = prefix + "7"
    }
    return t.tag()
}
