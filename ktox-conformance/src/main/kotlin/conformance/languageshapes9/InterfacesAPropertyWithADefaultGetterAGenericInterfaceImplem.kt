package conformance.languageshapes9.interfacesapropertywithadefaultgetteragenericinterfaceimplem

interface Named {
    val name: String
    val display: String get() = "<" + name + ">"
}

interface Repo<T> {
    fun all(): List<T>

    fun count(): Int = all().size
}

interface Entity : Named {
    val id: Int
}

class User(override val id: Int, override val name: String) : Entity

class UserRepo : Repo<User> {
    override fun all(): List<User> = listOf(User(1, "ann"), User(2, "bob"))
}

class NameRepo : Repo<String> {
    override fun all(): List<String> = listOf("x")
}

fun describeAny(x: Any): String =
    (if (x is Entity) "E" + x.id else "") + (if (x is Named) x.display else "") + (if (x is Repo<*>) "R" + x.count() else "")

fun probe(): String {
    val repo = UserRepo()
    val names = repo.all().joinToString(",") { it.display }
    return names + "|" + repo.count() + NameRepo().count() + "|" + describeAny(User(9, "z")) + describeAny(repo) + describeAny("s")
}
