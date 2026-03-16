package com.isycat.ktox.js.transpiler

import com.isycat.ktox.core.BaseTranspilerWriter

/**
 * Indentation-aware output writer for JavaScript code.
 *
 * Uses C-style brace blocks (`{` / `}`) — the same style as [com.isycat.ktox.cpp.transpiler.CppWriter].
 */
class JsWriter(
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

    override fun createInnerWriter(): JsWriter = JsWriter(indentUnit, indent)
}
