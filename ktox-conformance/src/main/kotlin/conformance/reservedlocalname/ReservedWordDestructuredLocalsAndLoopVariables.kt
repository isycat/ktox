package conformance.reservedlocalname.reservedworddestructuredlocalsandloopvariables

fun destructured(): String {
    val (delete, typename) = Pair(1, 2)
    var const = 0
    for (yield in 1..3) const += yield
    val arguments = delete + typename
    return "" + arguments + "," + const
}

fun probe(): String = destructured()
