package conformance.interfacedefaults.abydelegationforwarderreachesadefaultonthedelegate

interface Defaulted {
    fun hello(): String = "default"
}

class Plain : Defaulted

class DefaultWrap(d: Defaulted) : Defaulted by d

fun probe(): String = DefaultWrap(Plain()).hello() + "/" + Plain().hello()
