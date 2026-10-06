package conformance.objectexpression.anobjectwithmembersisequalonlytoitself

// Two object expressions holding the same values are two objects: equal only to themselves, in a set, a list and as a
// map key, unless the object says otherwise by overriding equals; one overriding toString prints by it, held as Any.
interface Named {
    val name: String
}

fun named(text: String): Named =
    object : Named {
        override val name = text
    }

fun sameName(text: String): Named =
    object : Named {
        override val name = text

        override fun equals(other: Any?): Boolean = other is Named && other.name == name

        override fun hashCode(): Int = name.hashCode()
    }

open class Keyed(
    val key: String,
) {
    override fun equals(other: Any?): Boolean = other is Keyed && other.key == key

    override fun hashCode(): Int = key.hashCode()
}

fun probe(): String {
    val plain: Any = object {
        val x = 1
    }
    val twin: Any = object {
        val x = 1
    }
    val keyed = object : Keyed("k") {}
    val held: Any = keyed
    val a: Any = object {
        val x = 1

        override fun toString(): String = "a"
    }
    val b: Any = object {
        val x = 1

        override fun toString(): String = "b"
    }
    val first = named("n")
    val second = named("n")
    val third = sameName("n")
    val fourth = sameName("n")
    return listOf(
        a == a,
        a == b,
        a.equals(b),
        setOf(a, b, a).size,
        first == second,
        first == first,
        setOf(first, second).size,
        listOf(first).contains(second),
        listOf(first).indexOf(second),
        mapOf(first to 1)[second],
        mapOf(first to 1)[first],
        third == fourth,
        setOf(third, fourth).size,
        listOf(third).contains(fourth),
        third.equals(fourth),
        third.hashCode() == fourth.hashCode(),
        mapOf(third to 1)[fourth],
        plain == twin,
        plain == plain,
        setOf(plain, twin).size,
        listOf(plain).contains(twin),
        keyed == Keyed("k"),
        Keyed("k") == keyed,
        held == Keyed("k"),
        setOf(held, Keyed("k")).size,
        first.name + second.name,
        "$a$b",
        listOf(a, b),
    ).toString()
}
