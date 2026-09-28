package conformance.constructorparameterinitializer.adelegatebuiltfromaconstructorparameter

interface Named {
    fun name(): String
}

class Impl(private val n: String) : Named {
    override fun name(): String = n
}

class Delegating(n: Int) : Named by Impl("w" + n)

fun probe(): String = Delegating(2).name()
