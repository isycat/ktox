package conformance.listofnotnullpositions.listofnotnullwithanullsafeargumentanswersinblockandexpressio

class Aimed(val asPocketUnit: String?)

class Events(val size: Int)

fun spreadTargets(events: Events?, aimed: Aimed?): List<String> {
    if (events == null) {
        return listOfNotNull(aimed?.asPocketUnit)
    }
    return listOf("battle")
}

fun nested(events: Events?, aimed: Aimed?): List<String> {
    if (events != null) {
        if (events.size > 0) {
            return listOfNotNull(aimed?.asPocketUnit)
        }
    }
    return emptyList()
}

fun counted(aimed: Aimed?): Int {
    val xs = listOfNotNull(aimed?.asPocketUnit)
    return xs.size + listOfNotNull(aimed?.asPocketUnit).size
}

fun probe(): String =
    "" + spreadTargets(null, Aimed("pikachu")).size + ":" + spreadTargets(null, Aimed(null)).size + ":" +
        nested(Events(1), Aimed("x")).size + ":" + nested(Events(0), Aimed("x")).size + ":" +
        counted(Aimed("x")) + ":" + counted(null)
