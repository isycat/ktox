package conformance.classsimplename.thisandaclassliteralbothanswertheruntimeclassname

open class Move {
    fun id(): String = this::class.simpleName!!
}

class furycutter : Move()

fun probe(): String = Move().id() + "/" + furycutter().id() + "/" + furycutter::class.simpleName
