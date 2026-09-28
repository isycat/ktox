package conformance.memberoverloadfaces.aninterfacedefaultoverloadingananymembersnamematerializesint

interface I {
    fun toString(prefix: String): String = prefix + "!"

    fun equals(other: Int): Boolean = other == 1

    fun hashCode(seed: Int): Int = seed + 1
}

class C : I

fun probe(): String {
    val c = C()
    return c.toString("a") + " " + c.equals(1) + " " + c.hashCode(2)
}
