package conformance.implicititparameter.alocalnameditisnoparameter

private val xs = listOf(3, 1, 2)

fun walked(): String =
    run {
        val it = xs.iterator()
        var text = ""
        while (it.hasNext()) text += it.next()
        text
    }

fun nested(): String = run { xs.map { it * 2 }.joinToString("") }

fun unused(): List<Int> = xs.map { 7 }

fun probe(): String = walked() + nested() + unused() + xs.map { it + 1 } + run { val it = 5; it * 2 }
