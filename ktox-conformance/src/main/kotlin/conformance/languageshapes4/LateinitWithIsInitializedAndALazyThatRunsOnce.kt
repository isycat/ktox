package conformance.languageshapes4.lateinitwithisinitializedandalazythatrunsonce

class Config {
    lateinit var name: String
    var loads = 0
    val expensive: Int by lazy {
        loads += 1
        21 * 2
    }

    fun ready(): Boolean = this::name.isInitialized
}

fun probe(): String {
    val c = Config()
    val before = c.ready()
    c.name = "cfg"
    val a = c.expensive
    val b = c.expensive
    return "" + before + c.ready() + "|" + c.name + "|" + a + b + "|" + c.loads
}
