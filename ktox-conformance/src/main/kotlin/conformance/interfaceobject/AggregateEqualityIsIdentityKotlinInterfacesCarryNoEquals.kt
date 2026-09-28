package conformance.interfaceobject.aggregateequalityisidentitykotlininterfacescarrynoequals

interface Opts {
    var count: Int
}

fun probe(): String {
    val a = object : Opts { override var count = 1 }
    val b = object : Opts { override var count = 1 }
    val c = a
    return "${a == b},${a == c},${a === c}"
}
