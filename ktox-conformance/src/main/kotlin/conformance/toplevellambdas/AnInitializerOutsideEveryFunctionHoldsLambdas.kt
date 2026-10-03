package conformance.toplevellambdas.aninitializeroutsideeveryfunctionholdslambdas

// An initializer outside every function - a top-level property, an object's, a companion's - may hold a lambda: a
// function value, a collection call's trailing lambda, an `if` read as a value.
val parse: (String) -> Int? = { it.toIntOrNull() }

val doubled = listOf(1, 2, 3).map { it * 2 }

val label = if (doubled.size > 2) "many" else "few"

val sizes = listOf("a", "bb").associateWith { it.length }

object Registry {
    val names = listOf("x", "y").map { it.uppercase() }
}

class Counter {
    companion object {
        val start = listOf(5, 6).sumOf { it * 10 }
    }
}

fun probe(): String =
    listOf(
        parse("7").toString(),
        parse("z").toString(),
        doubled.toString(),
        label,
        sizes.toString(),
        Registry.names.toString(),
        Counter.start.toString(),
    ).joinToString("\n")
