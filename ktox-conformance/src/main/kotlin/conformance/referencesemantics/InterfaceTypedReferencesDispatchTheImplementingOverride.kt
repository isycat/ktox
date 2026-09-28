package conformance.referencesemantics.interfacetypedreferencesdispatchtheimplementingoverride

interface Speaker {
    fun speak(): String
}
class Loud : Speaker {
    override fun speak(): String = "LOUD"
}
class Soft : Speaker {
    override fun speak(): String = "soft"
}
fun announce(s: Speaker): String = s.speak()
fun probe(): String = announce(Loud()) + "/" + announce(Soft())
