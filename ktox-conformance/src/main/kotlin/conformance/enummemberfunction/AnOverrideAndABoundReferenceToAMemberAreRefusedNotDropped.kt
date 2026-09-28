package conformance.enummemberfunction.anoverrideandaboundreferencetoamemberarerefusednotdropped

interface Named {
    fun title(): String
}

enum class Kind : Named {
    A,
    ;

    override fun title(): String = "a"
}

fun probe(): String = Kind.A.title()
