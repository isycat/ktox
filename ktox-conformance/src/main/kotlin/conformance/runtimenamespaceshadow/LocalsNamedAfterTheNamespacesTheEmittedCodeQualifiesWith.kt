package conformance.runtimenamespaceshadow.localsnamedafterthenamespacestheemittedcodequalifieswith

fun probe(): String {
    val std = "s"
    val ktox = listOf("a", "b")
    val joined = ktox.joinToString("-")
    return std + "," + joined + "," + ktox.size
}
