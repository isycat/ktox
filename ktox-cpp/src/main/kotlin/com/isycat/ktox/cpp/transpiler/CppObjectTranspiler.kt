package com.isycat.ktox.cpp.transpiler

import com.isycat.ktox.core.KtObjectTranspiler
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.declaredNativeName
import org.jetbrains.kotlin.psi.KtObjectDeclaration

/**
 * Handles C++ object (singleton and companion) transpilation.
 *
 * Companion object handling (expanding members into the parent scope) is
 * managed entirely by the core [KtObjectTranspiler.transpile] default — this
 * transpiler only needs to handle the singleton (non-companion) case.
 */
object CppObjectTranspiler : KtObjectTranspiler {
    override fun transpileObjectDeclaration(
        element: KtObjectDeclaration,
        context: TranspilerContext,
    ) {
        val writer = context.writer as? CppWriter ?: return
        // Non-companion object declarations always have a name in valid Kotlin.
        // Companion handling (which may be anonymous) is dealt with in the core transpile().
        val name = element.name ?: return

        val expr = context.expressionTranspiler as? CppExpressionTranspiler
        val fileTranspiler = (context as? CppFileTranspiler.CppTranspilerContext)?.fileTranspiler
        // An object that EXTENDS a reference class (`object Empty : Shape()`) IS that class: a class deriving from
        // it, whose one instance is a shared_ptr, so it stands where a Shape does (a sealed class's object case)
        // and compares by identity. A value struct could not.
        val superCall =
            element.superTypeListEntries.filterIsInstance<org.jetbrains.kotlin.psi.KtSuperTypeCallEntry>().firstOrNull()
        val superName = superCall?.typeReference?.text?.substringBefore('<')?.trim()
        val extendsReference = superName != null && fileTranspiler?.typeModel?.isPointer(superName) == true
        // The reference INTERFACES it implements (`data object Tick : Event`): a value struct is none of them, and could
        // not stand in a list of Events.
        val interfaceBases =
            element.superTypeListEntries
                .filter { it !is org.jetbrains.kotlin.psi.KtSuperTypeCallEntry }
                .mapNotNull { it.typeReference?.text?.trim() }
                .filter { fileTranspiler?.typeModel?.isPointer(it.substringBefore('<').trim()) == true }
        val asReference = extendsReference || (superCall == null && interfaceBases.isNotEmpty())
        // A data object prints its name (core's DATA_OBJECT_NAME).
        val printed = element.getUserData(com.isycat.ktox.core.KtoxLoweringPass.DATA_OBJECT_NAME)
        val initBlocks = element.body?.declarations.orEmpty().filterIsInstance<org.jetbrains.kotlin.psi.KtAnonymousInitializer>()
        if (asReference && expr != null) {
            // Its interfaces are VIRTUAL bases, as a class's are.
            val bases =
                listOfNotNull(superName.takeIf { extendsReference }).map { "public $it" } +
                    interfaceBases.map { "public virtual ${fileTranspiler!!.mapType(it, wrapPointer = false)}" } +
                    listOfNotNull("ktox::KtObject".takeIf { !extendsReference }).map { "public $it" }
            writer.beginBlock("class $name : ${bases.joinToString(", ")}")
            writer.line("public:")
            writer.line("static std::shared_ptr<$name> instance()")
            writer.beginBlock("")
            writer.line("static std::shared_ptr<$name> inst = std::make_shared<$name>();")
            writer.line("return inst;")
            writer.endBlock()
            writer.line()
            // By the base's parameters, defaults filled, a vararg packed: the constructor-call path's shape.
            val superArgs = superCall?.let { expr.buildCallElementArgList(it, context) } ?: ""
            writer.beginBlock(if (extendsReference) "$name() : $superName($superArgs)" else "$name()")
            for (init in initBlocks) {
                (init.body as? org.jetbrains.kotlin.psi.KtBlockExpression)?.let { expr.transpileBlock(it, context) }
            }
            writer.endBlock()
            writer.line()
            element.body?.declarations?.filter { it !is org.jetbrains.kotlin.psi.KtAnonymousInitializer }?.forEach { context.transpileDefault(it) }
            // An overriding property with no accessor body is a member the base's virtual accessor answers with.
            for (prop in element.body?.declarations.orEmpty().filterIsInstance<org.jetbrains.kotlin.psi.KtProperty>()) {
                if (!prop.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.OVERRIDE_KEYWORD) || prop.getter?.bodyExpression != null) continue
                val field = prop.declaredNativeName() ?: prop.name ?: continue
                val capName = (prop.name ?: continue).replaceFirstChar { it.uppercaseChar() }
                val type = prop.typeReference?.text?.let { fileTranspiler!!.mapType(it) } ?: "std::decay_t<decltype($field)>"
                writer.line("$type get$capName() const override { return $field; }")
                if (prop.isVar) writer.line("void set$capName($type value) override { $field = value; }")
            }
            // A data object prints its name; any other object no toString overrides, its JVM name (core's DEFAULT_TO_STRING).
            (printed ?: element.getUserData(com.isycat.ktox.core.KtoxLoweringPass.DEFAULT_TO_STRING))
                ?.let { writer.line("std::string toString() override { return \"$it\"; }") }
            writer.endBlock(";")
            writer.line()
            return
        }

        // Singleton pattern in C++: struct with a static instance() accessor.
        writer.beginBlock("struct $name")
        writer.line("static $name& instance()")
        writer.beginBlock("")
        writer.line("static $name inst;")
        writer.line("return inst;")
        writer.endBlock()
        writer.line()
        // The object's `init` blocks run once, when the singleton is first reached: in its constructor. Written as
        // bare statements among the members, they did not compile.
        if (initBlocks.isNotEmpty() && expr != null) {
            writer.beginBlock("$name()")
            for (init in initBlocks) {
                (init.body as? org.jetbrains.kotlin.psi.KtBlockExpression)?.let { expr.transpileBlock(it, context) }
            }
            writer.endBlock()
            writer.line()
        }
        element.body?.declarations?.filter { it !is org.jetbrains.kotlin.psi.KtAnonymousInitializer }?.forEach { context.transpileDefault(it) }
        (printed ?: element.getUserData(com.isycat.ktox.core.KtoxLoweringPass.DEFAULT_TO_STRING))
            ?.let { writer.line("std::string toString() { return \"$it\"; }") }
        writer.endBlock(";")
        writer.line()
    }
}
