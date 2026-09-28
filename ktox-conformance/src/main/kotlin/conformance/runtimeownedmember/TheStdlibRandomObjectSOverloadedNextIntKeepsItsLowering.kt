package conformance.runtimeownedmember.thestdlibrandomobjectsoverloadednextintkeepsitslowering

import kotlin.random.Random

fun probe(): String = "" + Random.nextInt(1, 2)
