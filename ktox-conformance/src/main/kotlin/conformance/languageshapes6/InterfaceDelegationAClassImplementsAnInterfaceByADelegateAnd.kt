package conformance.languageshapes6.interfacedelegationaclassimplementsaninterfacebyadelegateand

interface Repo {
    fun load(id: Int): String
    fun save(id: Int, v: String): Boolean
    fun describe(): String = "repo"
}

class MemRepo : Repo {
    private val data = mutableMapOf<Int, String>()
    override fun load(id: Int): String = data[id] ?: "?"
    override fun save(id: Int, v: String): Boolean {
        data[id] = v
        return true
    }
}

class Logged(private val base: Repo) : Repo by base {
    val log = mutableListOf<String>()
    override fun save(id: Int, v: String): Boolean {
        log.add("save" + id)
        return base.save(id, v)
    }
    override fun describe(): String = "logged:" + base.describe()
}

fun probe(): String {
    val r = Logged(MemRepo())
    r.save(1, "a")
    r.save(2, "b")
    return r.load(1) + r.load(3) + "|" + r.log + "|" + r.describe()
}
