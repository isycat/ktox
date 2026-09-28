package conformance.interfacedefaults.anobjectwithafieldbackedabstractpropertyanswerstheaccessor

interface HasName {
    val name: String
}

object O : HasName {
    override val name: String = "x"
}

fun probe(): String {
    val h: HasName = O
    return h.name
}
