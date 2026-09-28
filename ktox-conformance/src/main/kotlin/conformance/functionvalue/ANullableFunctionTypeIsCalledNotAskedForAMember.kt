package conformance.functionvalue.anullablefunctiontypeiscallednotaskedforamember

fun probe(): String {
    val yes: (() -> Boolean)? = { true }
    val no: (() -> Boolean)? = null
    return "${yes?.invoke()},${no?.invoke()}"
}
