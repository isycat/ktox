package conformance.nullablefunctioninvoke.anullablefunctionvalueinvokedsafelyrunsonlywhenitisthere

class Dialog {
    var raiseSignal: ((String) -> Unit)? = null
    var onShow: (() -> Unit)? = null
    var log: String = ""

    fun signal(sig: String) {
        if (sig != "") raiseSignal?.invoke(sig)
    }

    fun either(sig: String) {
        if (sig == "") onShow?.invoke() else raiseSignal?.invoke(sig)
    }

    fun relay(signals: List<String>) {
        for (s in signals) raiseSignal?.invoke(s)
    }

    fun pick(n: Int) {
        when (n) {
            1 -> onShow?.invoke()
            else -> raiseSignal?.invoke("n" + n)
        }
    }

    fun show() {
        onShow?.invoke()
    }
}

fun probe(): String {
    val d = Dialog()
    d.signal("early")
    d.either("")
    d.relay(listOf("x"))
    d.pick(1)
    d.show()
    d.raiseSignal = { d.log += "[" + it + "]" }
    d.onShow = { d.log += "shown" }
    d.signal("go")
    d.signal("")
    d.either("")
    d.either("e")
    d.relay(listOf("r1", "r2"))
    d.pick(1)
    d.pick(2)
    d.show()
    val add: ((Int, Int) -> Int)? = { a, b -> a + b }
    val none: ((Int, Int) -> Int)? = null
    return d.log + "|" + (add?.invoke(2, 3) ?: -1) + "|" + (none?.invoke(2, 3) ?: -1)
}
