package conformance.keywordmember.aclassskeywordnamedmembersarereachable

class C {
    fun or(x: Int): Int = x * 2
    val until: Int = 3
}

fun probe(): String = "" + C().or(4) + "," + C().until
