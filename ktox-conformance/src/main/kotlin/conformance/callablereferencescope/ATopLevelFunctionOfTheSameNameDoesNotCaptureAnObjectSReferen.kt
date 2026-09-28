package conformance.callablereferencescope.atoplevelfunctionofthesamenamedoesnotcaptureanobjectsreferen

fun register(listener: (String) -> String): (String) -> String = listener

fun handle(event: String): String = "top:$event"

object Mode {
    fun handle(event: String): String = "mode:$event"

    fun boot(): String = register(::handle)("go")
}

fun probe(): String = Mode.boot()
