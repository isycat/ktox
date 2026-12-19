package conformance.whenvaluetype.awhenwhosebranchesarealiteralandavalueanswersonetype

fun probe(): String {
    val name = "alice"
    val n = 3
    val answer = when (n) {
        1 -> "one"
        else -> name + "!"
    }
    return answer + "." + answer.length
}
