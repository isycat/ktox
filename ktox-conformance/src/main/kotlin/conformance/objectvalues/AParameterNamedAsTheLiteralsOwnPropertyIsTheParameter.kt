package conformance.objectvalues.aparameternamedastheliteralsownpropertyistheparameter

interface Styled {
    val style: String
    val tag: String get() = "plain"
}

open class Panel {
    var style: String = "own"

    fun made(style: String): Styled =
        object : Styled {
            override val style = style
        }

    fun withABody(style: String): Styled =
        object : Styled {
            override val style = style

            override val tag = "tagged $style"
        }

    fun inABlock(style: String): Styled =
        run {
            object : Styled {
                override val style = "[$style]"
            }
        }
}

object Layer : Panel() {
    fun create(style: String): Styled =
        object : Styled {
            override val style = style
        }

    fun wrapped(style: String): String = listOf(1).map { create(style + it).style }.first()
}

class Named(
    val label: String,
) {
    fun by(label: String): Styled =
        object : Styled {
            override val style = label

            override val tag get() = "$label/${this@Named.label}"
        }

    fun counted(): Styled {
        var tag = 1
        val made =
            object : Styled {
                override val style = "s"
                override val tag get() = "t7"
            }
        tag += 1
        val before = made.tag
        return object : Styled {
            override val style = before + tag
        }
    }
}

fun free(style: String): Styled =
    object : Styled {
        override val style = style
    }

fun probe(): String {
    val p = Panel()
    val b = p.withABody("b")
    return p.made("a").style + b.style + b.tag + p.inABlock("c").style + Layer.create("d").style +
        Layer.wrapped("e") + free(style = "f").style + p.style +
        Named("n").by(label = "l").let { it.style + it.tag } + Named("m").counted().let { it.style + it.tag }
}
