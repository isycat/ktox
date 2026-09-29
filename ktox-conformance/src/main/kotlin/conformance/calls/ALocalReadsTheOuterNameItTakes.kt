package conformance.calls.alocalreadstheouternameittakes

val tag = "top"

fun label(): String = "fn"

fun nested(tag: String): String {
    val inner = {
        val tag = tag + "?"
        tag
    }
    return inner() + tag
}

fun probe(): String {
    val early = { tag + "," + label() }
    val tag = tag + "1"
    val label = label() + "2"
    return tag + "," + label + "," + early() + "," + nested("p")
}
