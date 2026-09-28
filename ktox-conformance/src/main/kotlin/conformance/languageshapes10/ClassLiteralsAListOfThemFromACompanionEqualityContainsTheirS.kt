package conformance.languageshapes10.classliteralsalistofthemfromacompanionequalitycontainstheirs

import kotlin.reflect.KClass

open class Condition

class Focus : Condition()

class Cheer : Condition()

class Laser : Condition()

class PsychUp {
    fun copies(kind: KClass<*>): Boolean = SHARPENERS.contains(kind)

    companion object {
        val SHARPENERS = listOf(Focus::class, Cheer::class, Laser::class)
    }
}

fun probe(): String {
    val p = PsychUp()
    val names = PsychUp.SHARPENERS.map { it.simpleName ?: "?" }
    val same = Focus::class == Focus::class
    val differ = Focus::class == Cheer::class
    val stages = mapOf(Focus::class to 2, Cheer::class to 1)
    return "" + names + same + differ + p.copies(Cheer::class) + p.copies(Condition::class) + stages[Cheer::class] + stages.size
}
