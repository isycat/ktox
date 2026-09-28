package conformance.funinterfacevararg.afuninterfacevalueiscalledthroughitsmethodwithavararg

fun interface Command {
    fun run(name: String, vararg args: String): String
}

class Echo(val prefix: String) : Command {
    override fun run(name: String, vararg args: String): String = prefix + name + args.joinToString("/")
}

fun invoke(command: Command): String = command.run("cmd", "a", "b") + ";" + command.run("solo")

fun probe(): String =
    invoke { name, args -> name + args.size + args.joinToString(",") } + "|" +
        invoke(Command { name, args -> name.uppercase() + args.size }) + "|" +
        invoke(Echo(">"))
