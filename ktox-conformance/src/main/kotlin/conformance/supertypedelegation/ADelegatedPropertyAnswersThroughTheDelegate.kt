package conformance.supertypedelegation.adelegatedpropertyanswersthroughthedelegate

interface HasName {
    val name: String
}

class Impl : HasName {
    override val name: String = "bob"
}

class Wrapper(d: HasName) : HasName by d

fun probe(): String = Wrapper(Impl()).name
