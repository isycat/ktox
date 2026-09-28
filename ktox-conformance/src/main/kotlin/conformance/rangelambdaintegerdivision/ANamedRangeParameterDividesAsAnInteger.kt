package conformance.rangelambdaintegerdivision.anamedrangeparameterdividesasaninteger

private const val PER_SPAN = 4

fun probe(): String = (0..8).map { step -> step / PER_SPAN }.joinToString(",")
