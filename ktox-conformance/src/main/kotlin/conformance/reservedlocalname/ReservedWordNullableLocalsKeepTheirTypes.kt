package conformance.reservedlocalname.reservedwordnullablelocalskeeptheirtypes

fun nullable(): String {
    val switch: Int? = null
    val eval: String? = null
    return "x" + switch + eval
}

fun probe(): String = nullable()
