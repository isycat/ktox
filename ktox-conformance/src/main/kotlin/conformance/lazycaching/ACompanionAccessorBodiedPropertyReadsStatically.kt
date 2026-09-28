package conformance.lazycaching.acompanionaccessorbodiedpropertyreadsstatically

class Labeled {
    companion object {
        val label: String
            get() = "L"
    }
}

fun probe(): String = Labeled.label
