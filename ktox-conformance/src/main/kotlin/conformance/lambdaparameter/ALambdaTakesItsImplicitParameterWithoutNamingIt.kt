package conformance.lambdaparameter.alambdatakesitsimplicitparameterwithoutnamingit

fun apply1(x: Int, f: (Int) -> Int): Int = f(x)

fun probe(): String = "" + apply1(3) { 7 }
