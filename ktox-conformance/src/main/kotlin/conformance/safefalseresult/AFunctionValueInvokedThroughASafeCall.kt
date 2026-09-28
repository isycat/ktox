package conformance.safefalseresult.afunctionvalueinvokedthroughasafecall

fun makeFn(): (() -> Boolean)? = { false }

fun probe(): String {
    val f = makeFn()
    val g: Int.() -> Boolean = { this > 5 }
    val n: Int? = 3
    return "" + f?.invoke() + "," + n?.g()
}
