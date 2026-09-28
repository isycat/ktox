package conformance.functionvalue.asafechainthroughaclassproperty

class Flags(val on: Boolean)

class Holder(val flags: Flags?)

fun probe(): String {
    val h = Holder(Flags(true))
    val empty = Holder(null)
    return "${h.flags?.on},${empty.flags?.on}"
}
