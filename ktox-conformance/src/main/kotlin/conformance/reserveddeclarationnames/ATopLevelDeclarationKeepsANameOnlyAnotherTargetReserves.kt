package conformance.reserveddeclarationnames.atopleveldeclarationkeepsanameonlyanothertargetreserves

fun repeat(): Int = 7

fun yield(): Int = 8

fun probe(): String = "" + repeat() + "|" + yield()
