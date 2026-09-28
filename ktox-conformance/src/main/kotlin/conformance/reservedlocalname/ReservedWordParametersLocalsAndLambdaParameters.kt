package conformance.reservedlocalname.reservedwordparameterslocalsandlambdaparameters

fun f(new: Int, default: Int = 2): Int {
    val int = new + default
    val function = { let: Int -> let * int }
    return function(3)
}

fun probe(): String = "" + f(1) + "," + f(default = 5, new = 1)
