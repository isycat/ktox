package conformance.runtimeownedmember.stringsubstringoverloadslowertothestringhelper

fun probe(): String {
    val s = "hello world"
    return s.substring(6) + "|" + s.substring(0, 5)
}
