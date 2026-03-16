package game

import com.isycat.ktox.annotations.NativeName
import com.isycat.ktox.annotations.externalSource

@NativeName("Nessage")
fun nessage(nessage: String): Unit = externalSource()
