package conformance.languageshapes3.secondaryconstructorsandinitorder

class Pt(val x: Int, val y: Int) {
    val trace = mutableListOf<String>()

    constructor(v: Int) : this(v, v) {
        trace.add("sec")
    }

    constructor() : this(0)

    init {
        trace.add("init" + x + y)
    }

    val sum = x + y

    override fun toString(): String = "" + x + "," + y + ":" + sum + ":" + trace.joinToString("")
}

fun probe(): String = "" + Pt(1, 2) + "|" + Pt(3) + "|" + Pt()
