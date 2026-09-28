package conformance.supermemberdispatch.supercallreachesagrandparentimplementationthroughthemiddlecl

open class Root {
    open fun tag(): String = "root"
}

open class Middle : Root() {
    override fun tag(): String = "middle(" + super.tag() + ")"
}

class Leaf : Middle() {
    override fun tag(): String = "leaf(" + super.tag() + ")"
}

fun probe(): String = Leaf().tag()
