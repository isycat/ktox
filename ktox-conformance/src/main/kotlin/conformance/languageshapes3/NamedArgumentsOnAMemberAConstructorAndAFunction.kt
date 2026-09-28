package conformance.languageshapes3.namedargumentsonamemberaconstructorandafunction

class Sink {
    fun put(a: Int, b: Int = a * 2, c: String = "c", d: Boolean = false): String = "" + a + "/" + b + "/" + c + "/" + d

    fun tag(prefix: String = "<", body: String, suffix: String = ">"): String = prefix + body + suffix
}

class Config(val host: String = "h", val port: Int = 80, val secure: Boolean = false) {
    fun show(): String = host + ":" + port + ":" + secure
}

fun top(x: Int, y: Int = x + 1, label: String = "t"): String = label + (x * y)

fun probe(): String {
    val s = Sink()
    return s.put(1) + "|" + s.put(2, c = "z") + "|" + s.put(d = true, a = 3) + "|" + s.put(4, 5, d = true) + "|" + s.tag(body = "b") + "|" + s.tag(suffix = "]", body = "x", prefix = "[") + "|" + Config(port = 8080).show() + "|" + Config(secure = true, host = "q").show() + "|" + top(y = 3, x = 2) + "|" + top(5, label = "L")
}
