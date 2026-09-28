package conformance.languageshapes5.receiverlambdasandbuildersscopefunctionscurriedandcomposedla

class Html {
    private val parts = mutableListOf<String>()

    fun tag(name: String, body: String) {
        parts.add("<" + name + ">" + body + "</" + name + ">")
    }

    fun render() = parts.joinToString("")
}

fun html(block: Html.() -> Unit): String {
    val h = Html()
    h.block()
    return h.render()
}

fun build(block: StringBuilder.() -> Unit): String = StringBuilder().apply(block).toString()

fun probe(): String {
    val page = html {
        tag("h1", "title")
        tag("p", "body")
    }
    val s = build {
        append("a")
        append(1)
        append(true)
    }
    val chained = listOf(3, 1, 2).also { }.let { it.sorted() }.run { joinToString("-") }
    val w = with(StringBuilder()) {
        append("x")
        append("y")
        length
    }
    val adder: (Int) -> (Int) -> Int = { a -> { b -> a + b } }
    val add5 = adder(5)
    val compose: ((Int) -> Int, (Int) -> Int) -> (Int) -> Int = { f, g -> { x -> g(f(x)) } }
    val inc = { x: Int -> x + 1 }
    val dbl = { x: Int -> x * 2 }
    return page + "|" + s + "|" + chained + "|" + w + "|" + add5(3) + "|" + compose(inc, dbl)(4) + "|" + generateSequence(1) { it * 3 }.takeWhile { it < 100 }.toList().joinToString(",")
}
