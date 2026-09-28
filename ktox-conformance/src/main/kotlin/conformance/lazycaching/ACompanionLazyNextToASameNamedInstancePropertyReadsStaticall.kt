package conformance.lazycaching.acompanionlazynexttoasamenamedinstancepropertyreadsstaticall

var evals = 0

class InstBefore {
    val a: Int by lazy {
        evals += 1
        1
    }
}

class CompAfter {
    companion object {
        val a: Int by lazy {
            evals += 1
            2
        }
    }
}

fun probe(): String {
    val x = CompAfter.a
    return "" + x + "/" + evals
}
