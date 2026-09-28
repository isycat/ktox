package conformance.lambdaparameter.alambdatakingnothingmayholdanestedlambdathatnamesit

fun run0(block: () -> Int): Int = block()

fun apply1(x: Int, f: (Int) -> Int): Int = f(x)

fun probe(): String = "" + run0 { apply1(3) { it + 1 } }
