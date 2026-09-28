package conformance.interfacedefaults.adefaultgetterpropertyreadsthroughabydelegatingclass

interface Tagged {
    val tag: String get() = "d"
}

class Plain : Tagged

class Wrap(d: Tagged) : Tagged by d

fun probe(): String {
    val w: Tagged = Wrap(Plain())
    return w.tag
}
