package conformance.nestedclassifierreference.aclassifiernestedinanenumbodyemitsbeforetheenumtable

enum class Kind {
    A,
    B,
    ;

    class Tag(val label: String)
}

fun probe(): String = Kind.Tag("t").label
