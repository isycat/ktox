package conformance.languageshapes8.constructorsandpropertiesaprivateprimarywithasecondaryacompa

class Temperature private constructor(val celsius: Double) {
    constructor(fahrenheit: Int) : this((fahrenheit - 32) / 1.8)

    companion object {
        fun ofCelsius(c: Double): Temperature = Temperature(c)
    }
}

class Account(val owner: String) {
    var balance: Int = 0
        private set
    val log = mutableListOf<String>()
    var nickname: String = ""
        set(value) {
            field = value.trim().lowercase()
            log.add("nick")
        }

    init {
        log.add("init:" + owner)
    }

    constructor(owner: String, initial: Int) : this(owner) {
        balance = initial
        log.add("secondary")
    }

    fun deposit(n: Int) {
        require(n > 0)
        balance += n
    }
}

class Lazyish {
    var computed = 0
    val value: Int by lazy {
        computed++
        42
    }
}

class Late {
    lateinit var name: String

    fun ready(): Boolean = ::name.isInitialized
}

fun probe(): String {
    val t = Temperature(212)
    val t2 = Temperature.ofCelsius(20.0)
    val acc = Account("ann", 10)
    acc.deposit(5)
    acc.nickname = "  BOB "
    val lz = Lazyish()
    val v1 = lz.value
    val v2 = lz.value
    val late = Late()
    val before = late.ready()
    late.name = "x"
    val after = late.ready()
    return "" + t.celsius + "," + t2.celsius + "|" + acc.balance + acc.nickname + acc.log + "|" + v1 + v2 + lz.computed + "|" + before + after + late.name
}
