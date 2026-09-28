package conformance.supermemberdispatch.supercallrunsthebasebodyandthentheoverridesown

open class Base {
    var log: String = ""
    open fun onCreated() { log += "base " }
}

class Sub : Base() {
    override fun onCreated() {
        super.onCreated()
        log += "sub"
    }
}

fun probe(): String {
    val s = Sub()
    s.onCreated()
    return s.log
}
