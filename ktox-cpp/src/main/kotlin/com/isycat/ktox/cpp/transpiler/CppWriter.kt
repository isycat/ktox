package com.isycat.ktox.cpp.transpiler

import com.isycat.ktox.core.BaseTranspilerWriter

class CppWriter(
    indentUnit: String = "    ",
    initialIndent: Int = 0,
) : BaseTranspilerWriter(indentUnit = indentUnit, initialIndent = initialIndent) {

    fun line() = line("")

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
