import com.isycat.ktox.annotations.NativeName

@NativeName("Msg")
fun msg(message: String) {}

@NativeName("ListenToGameEvent")
fun listenToGameEvent(
    event: String,
    callback: (Any) -> Unit,
    context: Any?,
) {}
