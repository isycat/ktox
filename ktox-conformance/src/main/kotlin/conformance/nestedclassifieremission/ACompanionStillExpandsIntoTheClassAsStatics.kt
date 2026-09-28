package conformance.nestedclassifieremission.acompanionstillexpandsintotheclassasstatics

class WithCompanion {
    companion object {
        fun make(): Int = 5
    }
}

fun probe(): String = "" + WithCompanion.make()
