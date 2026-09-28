package conformance.rangelambdaintegerdivision.arangeparameterindexesalistatawholeposition

private const val PER_SPAN = 4

fun probe(): String {
    val odds = listOf(10, 20, 30)
    return (0..8).map { step -> odds[step / PER_SPAN] }.joinToString(",")
}
