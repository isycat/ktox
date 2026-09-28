package conformance.stringification.booleansandnullablesstringifyaskotlinspellsthem

fun probe(): String {
    val yes = true
    val no = false
    val absent: Int? = null
    val present: Int? = 5
    return "${yes}/${no}/${absent}/${present}"
}
