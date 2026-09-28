package conformance.interfacedefaults.adefaultgetteranswersthroughtheinterfaceandafieldoverrideans

interface Tagged {
    val tag: String get() = "d"
}

class Plain : Tagged

class Named : Tagged {
    override val tag: String = "n"
}

fun probe(): String {
    val a: Tagged = Plain()
    val b: Tagged = Named()
    return a.tag + "/" + b.tag
}
