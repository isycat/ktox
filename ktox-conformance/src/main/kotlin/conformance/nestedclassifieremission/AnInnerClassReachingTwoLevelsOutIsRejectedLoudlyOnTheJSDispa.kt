package conformance.nestedclassifieremission.aninnerclassreachingtwolevelsoutisrejectedloudlyonthejsdispa

val n = 99

class Outer(val n: Int) {
    inner class Mid {
        inner class In {
            fun get(): Int = n
        }

        fun make(): Int = In().get()
    }
}

fun probe(): String = "" + Outer(7).Mid().make()
