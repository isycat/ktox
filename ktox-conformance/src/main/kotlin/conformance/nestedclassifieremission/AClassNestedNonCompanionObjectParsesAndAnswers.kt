package conformance.nestedclassifieremission.aclassnestednoncompanionobjectparsesandanswers

class Holder {
    object Registry {
        fun tag(): String = "reg"
    }
}

fun probe(): String = Holder.Registry.tag()
