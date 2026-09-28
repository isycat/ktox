package conformance.languageshapes4.agenericinterfacewithadefaultimplementedandpassedgenerically

interface Repo<T> {
    fun get(id: Int): T?

    fun all(): List<T>

    fun count(): Int = all().size
}

class Names(private val items: List<String>) : Repo<String> {
    override fun get(id: Int): String? = items.getOrNull(id)

    override fun all(): List<String> = items
}

fun <T> describe(repo: Repo<T>): String = "" + repo.count() + ":" + repo.all().joinToString("+") + ":" + (repo.get(9) ?: "none")

fun probe(): String {
    val repo: Repo<String> = Names(listOf("ann", "bo"))
    return describe(repo) + "|" + repo.get(1) + "|" + Names(emptyList()).count()
}
