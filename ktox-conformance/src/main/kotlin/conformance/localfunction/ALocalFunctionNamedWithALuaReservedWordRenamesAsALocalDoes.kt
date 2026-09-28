package conformance.localfunction.alocalfunctionnamedwithaluareservedwordrenamesasalocaldoes

fun probe(): String {
    fun local(): String = "x"
    return local() + "y"
}
