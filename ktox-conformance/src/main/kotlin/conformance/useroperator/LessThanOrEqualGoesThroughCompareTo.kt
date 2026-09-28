package conformance.useroperator.lessthanorequalgoesthroughcompareto

class Vec(val x: Int) {
    operator fun compareTo(o: Vec): Int = x - o.x
}

fun probe(): String = (Vec(2) <= Vec(10)).toString()
