package conformance.languageshapes9.scopefunctionsandbuildersapplybuildinganobjectwithansweringa

class Config {
    var host = "localhost"
    var port = 80
    val tags = mutableListOf<String>()

    override fun toString(): String = host + ":" + port + tags
}

fun probe(): String {
    val cfg =
        Config().apply {
            host = "example.org"
            port = 8080
            tags += "a"
        }
    val summary = with(cfg) { host.length + port }
    val maybe: Config? = null
    val r = maybe?.run { port } ?: -1
    val seen = mutableListOf<String>()
    val v = "value".also { seen.add(it) }.length
    val s =
        buildString {
            append("[")
            listOf(1, 2, 3).joinTo(this, separator = ";")
            append("]")
        }
    val sb = StringBuilder("x")
    listOf("p", "q").joinTo(sb, prefix = "<", postfix = ">")
    return "" + cfg + summary + r + seen + v + s + sb
}
