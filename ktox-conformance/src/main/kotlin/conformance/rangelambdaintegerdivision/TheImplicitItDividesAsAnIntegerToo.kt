package conformance.rangelambdaintegerdivision.theimplicititdividesasanintegertoo

fun probe(): String = (0 until 6).map { it / 2 }.joinToString(",")
