package conformance.programnames.aclassnamedlististheprogramsown

class List {
    fun isEmpty(): String = "mine"

    val size: String = "sized"

    fun first(): String = "one"
}

class Holder {
    val list = List()

    fun ask() = list.isEmpty() + list.first()
}

fun probe(): String {
    val mine = List()
    return mine.isEmpty() + mine.size + mine.first() + Holder().ask() + List().isEmpty()
}
