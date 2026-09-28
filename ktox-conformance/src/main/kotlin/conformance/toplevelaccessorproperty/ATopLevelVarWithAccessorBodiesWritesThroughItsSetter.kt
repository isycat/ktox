package conformance.toplevelaccessorproperty.atoplevelvarwithaccessorbodieswritesthroughitssetter

var store = "10"

var top: String
    get() = store
    set(value) {
        store = "wrote:" + value
    }

fun probe(): String {
    val before = top
    top = "3"
    return before + "/" + top
}
