package conformance.keywordmember.anobjectskeywordnamedmembersarereachable2

object O {
    fun end(x: Int): Int = x + 1
    val then: Int = 5
    fun delete(x: Int): Int = x * 10
}

fun probe(): String = "" + O.end(1) + "," + O.then + "," + O.delete(2)
