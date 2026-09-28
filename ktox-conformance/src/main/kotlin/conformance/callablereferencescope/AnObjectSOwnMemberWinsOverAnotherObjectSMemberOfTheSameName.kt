package conformance.callablereferencescope.anobjectsownmemberwinsoveranotherobjectsmemberofthesamename

fun register(listener: (String) -> String): (String) -> String = listener

object Machine {
    fun handle(event: String): String = "machine:$event"
}

object Mode {
    fun handle(event: String): String = "mode:$event"

    fun boot(): String = register(::handle)("go")
}

fun probe(): String = Mode.boot()
