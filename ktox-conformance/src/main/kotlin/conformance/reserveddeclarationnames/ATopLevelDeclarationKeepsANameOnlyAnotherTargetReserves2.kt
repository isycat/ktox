package conformance.reserveddeclarationnames.atopleveldeclarationkeepsanameonlyanothertargetreserves2

fun repeat(): Int = 7

fun register(): Int = 8

fun probe(): String = "" + repeat() + "|" + register()
