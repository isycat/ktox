package conformance.functionvalueinvokearguments.acallthroughafunctionvaluepassesexactlyitsownarguments

class Speaker {
    operator fun invoke(text: String, a: Int = 0, b: Int = 0, c: Int = 0): String = text + (a + b + c)
}

fun probe(): String {
    val add: ((Int, Int) -> Int)? = { a, b -> a + b }
    val twice: (Int, () -> Int) -> Int = { a, f -> a + f() + f() }
    val maybeTwice: ((Int, () -> Int) -> Int)? = twice
    return listOf(
        add?.invoke(2, 3),
        twice.invoke(1) { 2 },
        maybeTwice?.invoke(1) { 3 },
        Speaker()("hi", 1),
        Speaker().invoke("yo"),
    ).joinToString("|")
}
