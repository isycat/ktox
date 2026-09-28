package conformance.nullintemplate.apresentstringinatemplatereadsitsvalue

fun probe(): String {
    val s: String? = "hi"
    return "v=$s"
}
