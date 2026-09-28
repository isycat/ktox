package conformance.nestedclassifieremission.aninterfacenestedclassifierisrejectedloudly

interface Contract {
    class Impl(val v: Int)
}

fun probe(): String = "" + Contract.Impl(2).v
