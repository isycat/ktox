package conformance.keywordmember.aclassskeywordnamedmembersarereachable2

class C {
    fun or(x: Int): Int = x * 2
    val new: Int = 3
}

fun probe(): String = "" + C().or(4) + "," + C().new
