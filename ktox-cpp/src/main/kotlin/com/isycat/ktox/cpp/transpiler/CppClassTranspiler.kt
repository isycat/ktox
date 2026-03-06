package com.isycat.ktox.cpp.transpiler

import com.isycat.ktox.core.KtClassTranspiler
import com.isycat.ktox.core.TranspilerContext
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtSuperTypeCallEntry

object CppClassTranspiler : KtClassTranspiler {

    override fun transpileClassDeclaration(cls: KtClass, context: TranspilerContext) {
        val writer = context.writer as? CppWriter ?: return
        val ctx = context as? CppFileTranspiler.CppTranspilerContext ?: return
        val fileTranspiler = ctx.fileTranspiler
        val name = cls.name ?: return

        val typeParams = cls.typeParameters
        if (typeParams.isNotEmpty()) {
            writer.line("template <${typeParams.joinToString(", ") { "typename ${it.name ?: "T"}" }}>")
        }

        val superClass = cls.superTypeListEntries
            .filterIsInstance<KtSuperTypeCallEntry>()
            .firstOrNull()
            ?.typeReference?.text?.substringBefore("(")

        val classHeader = if (superClass != null) "struct $name : public $superClass" else "struct $name"
        writer.beginBlock(classHeader)

        // Constructor parameters as member fields
        val ctorParams = cls.primaryConstructorParameters
        for (param in ctorParams) {
            val pName = param.name ?: continue
            val pType = param.typeReference?.text?.let { fileTranspiler.mapType(it) } ?: "auto"
            writer.line("$pType $pName;")
        }

        // Member properties declared in the body
        val body = cls.body
        if (body != null) {
            for (decl in body.declarations) {
                if (decl is KtProperty) {
                    val pName = decl.name ?: continue
                    val pType = decl.typeReference?.text?.let { fileTranspiler.mapType(it) } ?: "auto"
                    writer.line("$pType $pName;")
                }
            }
        }

        // Constructor initializer list
        if (ctorParams.isNotEmpty()) {
            val paramList = ctorParams.joinToString(", ") { param ->
                val pName = param.name ?: "_"
                val pType = param.typeReference?.text?.let { fileTranspiler.mapType(it) } ?: "auto"
                "$pType $pName"
            }
            val initList = ctorParams.joinToString(", ") { "${it.name ?: "_"}(${it.name ?: "_"})" }
            writer.line()
            writer.line("$name($paramList) : $initList {}")
        }

        writer.line()

        // Member functions
        if (body != null) {
            for (decl in body.declarations) {
                if (decl is KtNamedFunction) {
                    context.transpileDefault(decl)
                }
            }
        }

        writer.endBlock(";")
        writer.line()
    }

    override fun transpileInterfaceDeclaration(iface: KtClass, context: TranspilerContext) {
        val writer = context.writer as? CppWriter ?: return
        val ctx = context as? CppFileTranspiler.CppTranspilerContext ?: return
        val name = iface.name ?: return
        writer.beginBlock("struct $name")
        iface.body?.declarations?.forEach { decl ->
            if (decl is KtNamedFunction) {
                val returnType = ctx.fileTranspiler.buildReturnType(decl)
                val params = ctx.fileTranspiler.buildParamList(decl)
                writer.line("virtual $returnType ${decl.name ?: "unknown"}($params) = 0;")
            }
        }
        writer.line("virtual ~$name() = default;")
        writer.endBlock(";")
        writer.line()
    }

    override fun transpileEnumClassDeclaration(enum: KtClass, context: TranspilerContext) {
        val writer = context.writer as? CppWriter ?: return
        val name = enum.name ?: return
        writer.beginBlock("enum class $name")
        val entries = enum.body?.enumEntries ?: emptyList()
        entries.forEachIndexed { i, entry ->
            val comma = if (i < entries.lastIndex) "," else ""
            writer.line("${entry.name}$comma")
        }
        writer.endBlock(";")
        writer.line()
    }

    override fun transpileConstructorCall(call: KtCallExpression, context: TranspilerContext): String {
        val callee = call.calleeExpression?.text ?: ""
        val args = call.valueArguments.joinToString(", ") {
            it.getArgumentExpression()?.let { e ->
                context.expressionTranspiler.asExpression(e, context)
            } ?: ""
        }
        return "$callee($args)"
    }
}
