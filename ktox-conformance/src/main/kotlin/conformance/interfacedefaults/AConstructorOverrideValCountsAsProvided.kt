package conformance.interfacedefaults.aconstructoroverridevalcountsasprovided

interface Labeled {
    val label: String get() = "d"
}

class Impl(override val label: String) : Labeled

fun probe(): String {
    val x: Labeled = Impl("own")
    return x.label
}
