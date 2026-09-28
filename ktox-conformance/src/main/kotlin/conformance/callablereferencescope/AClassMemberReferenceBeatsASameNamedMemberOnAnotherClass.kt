package conformance.callablereferencescope.aclassmemberreferencebeatsasamenamedmemberonanotherclass

fun register(listener: (String) -> String): (String) -> String = listener

class Other {
    fun handle(event: String): String = "other:$event"
}

class Owner {
    fun handle(event: String): String = "owner:$event"

    fun boot(): String = register(::handle)("go")
}

fun probe(): String = Owner().boot()
