package conformance.scopetemporary.letonaconstructedobject

class G(val n: Int) {
    var total = n
}

fun probe(): String = "" + G(3).let { it.n * 2 }
