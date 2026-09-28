package conformance.localfunction.alocalfunctiondeclareslocalinthebodyitsitsin

class Counter(val base: Int) {
    fun total(): Int {
        fun twice(n: Int): Int = n * 2
        return twice(base) + twice(1)
    }
}

fun probe(): String = "" + Counter(4).total()
