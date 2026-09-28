package conformance.keywordmember.acompanionskeywordnamedmembersarereachable2

class C {
    companion object {
        fun repeat(x: Int): Int = x - 1
    }
}

fun probe(): String = "" + C.repeat(9)
