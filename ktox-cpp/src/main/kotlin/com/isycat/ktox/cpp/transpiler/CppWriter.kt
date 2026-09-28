package com.isycat.ktox.cpp.transpiler

import com.isycat.ktox.core.BaseTranspilerWriter

class CppWriter(
    indentUnit: String = "    ",
    initialIndent: Int = 0,
) : BaseTranspilerWriter(indentUnit = indentUnit, initialIndent = initialIndent) {
    fun line() = line("")

    /** Where the text written so far ends, for [takeFrom]. */
    fun mark(): Int = sb.length

    /** Removes and answers the text written since [mark] (a caller moving what an expansion wrote elsewhere). */
    fun takeFrom(mark: Int): String {
        val text = sb.substring(mark)
        sb.setLength(mark)
        outputLineCount -= text.count { it == '\n' }
        return text
    }

    override fun openBlock(header: String) {
        if (header.isNotEmpty()) {
            line("$header {")
        } else {
            line("{")
        }
        indent()
    }

    override fun closeBlock(footer: String) {
        dedent()
        if (footer.isNotEmpty()) {
            line("}$footer")
        } else {
            line("}")
        }
    }

    override fun createInnerWriter(): CppWriter = CppWriter(indentUnit, indent)
}
