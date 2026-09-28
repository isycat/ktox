package conformance.keywordmember.acompanionskeywordnamedmembersarereachable

class C {
    companion object {
        fun repeat(x: Int): Int = x - 1
        val elseif: Int = 7
    }
}

fun probe(): String = "" + C.repeat(9) + "," + C.elseif
