package conformance.abstractpropertyaccess.avarabstractpropertywritesthroughtheinterface

interface Counter {
    var hits: Int
}

class FieldBacked(override var hits: Int) : Counter

fun bump(c: Counter): Int {
    c.hits = c.hits + 1
    return c.hits
}

fun probe(): String = bump(FieldBacked(1)).toString()
