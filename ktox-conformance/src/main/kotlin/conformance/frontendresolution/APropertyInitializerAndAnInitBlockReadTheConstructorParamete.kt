package conformance.frontendresolution.apropertyinitializerandaninitblockreadtheconstructorparamete

class Step(id: String) {
    var id: String = id
        internal set

    var echo = ""

    init {
        echo = id + "!"
    }
}

fun probe(): String {
    val s = Step("s1")
    return s.id + " " + s.echo
}
