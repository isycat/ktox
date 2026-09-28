package conformance.keywordmember.anobjectskeywordnamedmembersarereachable

object O {
    fun end(x: Int): Int = x + 1
    val then: Int = 5
}

fun probe(): String = "" + O.end(1) + "," + O.then
