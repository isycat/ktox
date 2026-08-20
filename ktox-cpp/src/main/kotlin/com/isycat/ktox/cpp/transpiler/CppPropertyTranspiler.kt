package com.isycat.ktox.cpp.transpiler

import com.isycat.ktox.core.KtPropertyTranspiler
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.declaredExtensionReceiverPrefix
import com.isycat.ktox.core.declaredNativeName
import com.isycat.ktox.core.isLazyDelegate
import com.isycat.ktox.core.lazyDelegateBody
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtObjectDeclaration
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtStringTemplateExpression

object CppPropertyTranspiler : KtPropertyTranspiler {
    /**
     * The `@ReplaceReferencesWithLiteral` skip is handled by the core [KtPropertyTranspiler.transpile];
     * only properties that genuinely need a declaration reach this method.  [nativeGetName] and
     * [nativeSetName] are passed from core to indicate whether `@get/@set:NativeName` accessors
     * were already emitted; C++ handles member accessor generation in [CppClassTranspiler] so these
     * are accepted but not used here.
     */
    override fun transpileProperty(
        element: KtProperty,
        nativeGetName: String?,
        nativeSetName: String?,
        context: TranspilerContext,
    ) {
        val writer = context.writer as? CppWriter ?: return
        val expr = context.expressionTranspiler as? CppExpressionTranspiler ?: return
        val ctx = context as? CppFileTranspiler.CppTranspilerContext ?: return
        val fileTranspiler = ctx.fileTranspiler
        val owner = expr.getOwnerClass()

        if (owner != null) {
            // Member properties are declared as fields in CppClassTranspiler.
            // Only emit static initializers for object/companion declarations.
            val isStatic = element.parent?.parent is KtObjectDeclaration
            if (isStatic && element.initializer != null) {
                val name = element.name ?: return
                // A string-literal VAR deduces `const char*` under auto — no `+=`, no
                // std::string reassignment. A constexpr VAL keeps auto: std::string is not
                // constexpr-constructible under C++17 and const char* reads fine.
                val type =
                    element.typeReference?.text?.let { fileTranspiler.mapType(it) }
                        ?: if (element.isVar && element.initializer is KtStringTemplateExpression) {
                            "std::string"
                        } else {
                            "auto"
                        }
                // C++17: val → `static constexpr`, var → `static inline`
                val staticKw = if (element.isVar) "static inline" else "static constexpr"
                writer.line("$staticKw $type $name = ${expr.asExpression(element.initializer!!, context)};")
                writer.line()
            }
            // An object/companion `by lazy` is a STATIC slot + getter — the accessor shape every
            // read site calls (`Registry::getSlots()`, and through `instance().getX()` for a
            // singleton, since a static member is callable via an instance). No branch matched a
            // static lazy before, so the property emitted NOTHING and the first read was a loud
            // compile error — the cpp face of the JS #133 hole.
            if (isStatic && element.isLazyDelegate()) {
                val name = element.name ?: return
                val type = element.typeReference?.text?.let { fileTranspiler.mapType(it) } ?: "auto"
                val lazyBody = element.lazyDelegateBody() as? KtBlockExpression
                writer.line("static inline std::optional<$type> __${name}_lazy;")
                writer.beginBlock("static $type get${name.replaceFirstChar { it.uppercaseChar() }}()")
                writer.beginBlock("if (!__${name}_lazy.has_value())")
                if (lazyBody != null) {
                    writer.line("__${name}_lazy.emplace(${expr.lazyMemoValue(lazyBody, context, type)});")
                }
                writer.endBlock()
                writer.line("return *__${name}_lazy;")
                writer.endBlock()
                writer.line()
                return
            }
            // Member accessor methods (explicit getter/setter/lazy) are emitted in CppClassTranspiler.
            return
        }

        // Top-level property
        val name = element.declaredNativeName() ?: element.name ?: return
        // A bare string literal deduces `const char*` under auto, which cannot take a later
        // `+=` or std::string assignment — the same trap the LOCAL declaration path already
        // sidesteps (see CppExpressionTranspiler's declaration typing).
        val type =
            element.typeReference?.text?.let { fileTranspiler.mapType(it) }
                ?: if (element.initializer is KtStringTemplateExpression) "std::string" else "auto"
        val keyword = if (element.isVar) "" else "const "

        // An EXTENSION property's getter is a FREE function taking the receiver as its argument —
        // the shape every use site of it calls, and the shape an extension FUNCTION here already
        // had. It used to emit a receiverless `getAsOffer()` whose body read `this`, which in C++
        // does not even compile once anything reads the property (#247).
        if (transpileExtensionPropertyGetter(element, type, expr, context, writer, fileTranspiler)) return

        // Top-level `by lazy { }` → static optional + getter function. The memo is EMPLACED,
        // never assigned — see [CppExpressionTranspiler.lazyMemoValue] for both halves of why.
        if (element.isLazyDelegate()) {
            val lazyBody = element.lazyDelegateBody() as? KtBlockExpression
            writer.line("static std::optional<$type> __${name}_lazy;")
            writer.beginBlock("$type get${name.replaceFirstChar { it.uppercaseChar() }}()")
            writer.beginBlock("if (!__${name}_lazy.has_value())")
            if (lazyBody != null) {
                writer.line("__${name}_lazy.emplace(${expr.lazyMemoValue(lazyBody, context, type)});")
            }
            writer.endBlock()
            writer.line("return *__${name}_lazy;")
            writer.endBlock()
            writer.line()
            return
        }

        // Top-level property with explicit getter → emit as a function
        val getter = element.getter
        if (getter?.bodyExpression != null) {
            val getterBody = getter.bodyExpression!!
            if (getterBody is KtBlockExpression) {
                writer.beginBlock("$type get${name.replaceFirstChar { it.uppercaseChar() }}()")
                expr.transpileBlock(getterBody, context)
                writer.endBlock()
            } else {
                writer.beginBlock("$type get${name.replaceFirstChar { it.uppercaseChar() }}()")
                writer.line("return ${expr.asExpression(getterBody, context)};")
                writer.endBlock()
            }
            writer.line()
            // Also emit setter if present
            val setter = element.setter
            if (element.isVar && setter?.bodyExpression != null) {
                val setterBody = setter.bodyExpression!!
                val paramName = setter.parameter?.name ?: "value"
                if (setterBody is KtBlockExpression) {
                    writer.beginBlock(
                        "void set${name.replaceFirstChar { it.uppercaseChar() }}($type $paramName)",
                    )
                    expr.transpileBlock(setterBody, context)
                    writer.endBlock()
                } else {
                    writer.beginBlock(
                        "void set${name.replaceFirstChar { it.uppercaseChar() }}($type $paramName)",
                    )
                    writer.line("${expr.asExpression(setterBody, context)};")
                    writer.endBlock()
                }
                writer.line()
            }
            return
        }

        val init = element.initializer
        if (init != null) {
            writer.line("$keyword$type $name = ${expr.asExpression(init, context)};")
        } else {
            writer.line("$keyword$type $name;")
        }
        writer.line()
    }

    /**
     * Emits an extension property's getter as `<type> <Prefix>_<name>(<Receiver> self)`, the shape
     * every use site of it calls. [Prefix] is CORE's — the lowering resolved which prefix the free
     * face is named with and stamped the declaration, and the same resolution renamed the reads, so
     * re-deriving it here could only disagree with them.
     *
     * Returns false when core named no free face for the receiver (a primitive-ish receiver, whose
     * names the language owns, or an unbounded type parameter): C++ routes neither, so the caller's
     * historic emission stands rather than a new name nothing calls.
     */
    private fun transpileExtensionPropertyGetter(
        element: KtProperty,
        type: String,
        expr: CppExpressionTranspiler,
        context: TranspilerContext,
        writer: CppWriter,
        fileTranspiler: CppFileTranspiler,
    ): Boolean {
        val receiverTypeRef = element.receiverTypeReference ?: return false
        val prefix = element.declaredExtensionReceiverPrefix() ?: return false
        val body = element.getter?.bodyExpression ?: return false
        // The property's own @NativeName renames the free function's suffix — the same
        // composition core's read resolution uses, so the two cannot drift apart.
        val emittedName = element.declaredNativeName() ?: element.name ?: return false
        val receiverType = fileTranspiler.mapType(receiverTypeRef.text)
        // `this` in the body IS the receiver parameter — the same rebinding an extension FUNCTION's
        // body gets (CppFunctionTranspiler), so both faces of one receiver read it the same way.
        val selfIsPointer =
            !receiverTypeRef.text.trim().endsWith("?") &&
                fileTranspiler.typeModel.isPointer(receiverTypeRef.text)
        val bodyExpr =
            CppExpressionTranspiler(
                writer,
                expr.getOwnerClass(),
                fileTranspiler,
                receiverAlias = "self",
                receiverAliasIsPointer = selfIsPointer,
            )
        val bodyCtx = context.makeInner(writer, bodyExpr)
        writer.beginBlock("$type ${prefix}_$emittedName($receiverType self)")
        if (body is KtBlockExpression) {
            bodyExpr.transpileBlock(body, bodyCtx)
        } else {
            writer.line("return ${bodyExpr.asExpression(body, bodyCtx)};")
        }
        writer.endBlock()
        writer.line()
        return true
    }
}
