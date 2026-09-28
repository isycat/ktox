package conformance.nullintemplate.anullofanothertypereadsnulltoo

fun probe(): String {
    val n: Int? = null
    return "n=$n"
}
