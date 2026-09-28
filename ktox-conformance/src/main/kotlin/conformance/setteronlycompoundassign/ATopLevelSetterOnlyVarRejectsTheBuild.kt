package conformance.setteronlycompoundassign.atoplevelsetteronlyvarrejectsthebuild

var sets = 0

var total: Int = 0
    set(value) {
        field = value
        sets += 1
    }

fun probe(): String = "$total"
