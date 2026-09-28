package conformance.propertydelegation.alocaldelegatesobservablestillrejectsaslocal

import kotlin.properties.Delegates

fun probe(): String {
    var watched: String by Delegates.observable("i") { _, _, _ -> }
    return watched
}
