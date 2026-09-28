package conformance.runtimenamespaceshadow.aparameternamedstd

fun shadowedParameter(std: Int): String {
    val ktox = "k$std"
    return ktox + "," + ktox.length
}

fun probe(): String = shadowedParameter(3)
