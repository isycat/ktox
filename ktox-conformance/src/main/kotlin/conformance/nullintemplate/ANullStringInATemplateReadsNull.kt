package conformance.nullintemplate.anullstringinatemplatereadsnull

fun probe(): String {
    val s: String? = null
    return "v=$s"
}
