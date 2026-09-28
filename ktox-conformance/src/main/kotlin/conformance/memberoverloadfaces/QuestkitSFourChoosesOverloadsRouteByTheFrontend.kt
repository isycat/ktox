package conformance.memberoverloadfaces.questkitsfourchoosesoverloadsroutebythefrontend

class Choice(val text: String)

class Row(val text: String)

class Step(val count: Int)

class PlayerVoice {
    val log = mutableListOf<String>()

    fun chooses(vararg choices: Choice): Step {
        log.add("many:" + choices.size)
        return Step(choices.size)
    }

    infix fun chooses(text: String): Row {
        log.add("text:" + text)
        return Row(text)
    }

    infix fun chooses(text: () -> String): Row {
        val t = text()
        log.add("fn:" + t)
        return Row(t)
    }

    infix fun chooses(choice: Choice): Row {
        log.add("row:" + choice.text)
        return Row(choice.text)
    }
}

fun probe(): String {
    val player = PlayerVoice()
    val a = Choice("a")
    val s1 = player.chooses(a, Choice("b")).count
    val r1 = (player chooses "Okay").text
    val r2 = (player chooses { "Late" }).text
    val r3 = (player chooses a).text
    val r4 = player.chooses(a).text
    val r5 = player.chooses { "Block" }.text
    return "" + s1 + "," + r1 + "," + r2 + "," + r3 + "," + r4 + "," + r5 + " | " + player.log.joinToString(";")
}
