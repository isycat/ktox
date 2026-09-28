package conformance.collectionedgeops.anifexpressionjoinsastringandastring

fun label(x: String?): String = if (x == null) "-" else x

fun probe(): String = label(null) + "|" + label("v")
