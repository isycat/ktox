package conformance.calls.alocalreadsthememberitisnamedlike

class Holder(val size: Int) {
    val tag = "member"

    fun describe(): String {
        val tag = tag + "!"
        val size = size + 1
        return tag + size
    }
}

fun probe(): String = Holder(2).describe()
