package conformance.interfaceobject.apuredatainterfaceconstructsthroughitsdesignatedinitialiser

interface Opts {
    var count: Int
    var label: String
}

fun make(): Opts = object : Opts {
    override var count = 7
    override var label = "up"
}

fun probe(): String {
    val opts = make()
    return "${opts.count}/${opts.label}"
}
