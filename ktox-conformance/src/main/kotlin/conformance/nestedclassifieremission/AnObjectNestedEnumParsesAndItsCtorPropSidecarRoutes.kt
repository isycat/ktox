package conformance.nestedclassifieremission.anobjectnestedenumparsesanditsctorpropsidecarroutes

object Holder {
    enum class Verdict(val wire: String) {
        YES("y"),
        NO("n"),
    }
}

fun probe(): String = Holder.Verdict.YES.wire
