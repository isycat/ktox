package conformance.objectexpressions.anobjectexpressionsinitializerreadstheenclosingparameter

// An object expression's property initializer that names an enclosing function's parameter reads the PARAMETER: a
// local wins over the enclosing class's same-named member and over the object's own property it initializes, whether
// the object is held in a local or handed straight to a call.
interface Props {
    val style: String
    val size: Int
}

private fun describe(props: Props): String = props.style + "/" + props.size

class Layer(
    val size: Int,
) {
    val style: String = "layer"

    fun child(
        id: String,
        style: String = "",
    ): String {
        val props = object : Props {
            override val style = style
            override val size = this@Layer.size + 1
        }
        return id + ":" + describe(props) + ":" + describe(object : Props {
            override val style = style + "!"
            override val size = id.length
        })
    }
}

fun probe(): String = listOf(Layer(2).child("a", "param"), Layer(5).child("b")).toString()
