package com.isycat.ktox.cpp.transpiler

import org.jetbrains.kotlin.psi.psiUtil.containingClassOrObject
import com.isycat.ktox.core.KtFunctionTranspiler
import com.isycat.ktox.core.KtoxLoweringPass
import com.isycat.ktox.core.TranspilerContext
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtObjectDeclaration

object CppFunctionTranspiler : KtFunctionTranspiler {
    // C++ has real overloading — same-named definitions in one scope are legal.
    override fun supportsOverloadedDefinitions(): Boolean = true

    override fun transpileNamedFunction(
        element: KtNamedFunction,
        name: String,
        context: TranspilerContext,
    ) {
        val ctx = context as? CppFileTranspiler.CppTranspilerContext ?: return
        val fileTranspiler = ctx.fileTranspiler
        val writer = context.writer as? CppWriter ?: return
        // A prototype needs a spelled return type: a deduced one cannot be called before its definition is seen.
        if (fileTranspiler.prototypeMode && fileTranspiler.resolvedReturnType(element) == "auto") return
        // A function of the Kotlin-written runtime core declared into this file (KtoxKotlinRuntime.DECLARED) is declared
        // into EVERY file of the package that calls it, and a package's files are one namespace in C++, included into one
        // translation unit: two files declaring it were two definitions of one function, and two prototypes giving its
        // defaults twice. Each is guarded by its package, name and parameters, and a definition is written after its
        // prototype, never with the defaults the prototype gives.
        val runtimeGuard = runtimeDeclarationGuard(element, name)
        if (runtimeGuard != null && !fileTranspiler.prototypeMode && !fileTranspiler.isPrototyped(element) &&
            fileTranspiler.resolvedReturnType(element) != "auto"
        ) {
            fileTranspiler.prototypeMode = true
            try {
                transpileNamedFunction(element, name, context)
            } finally {
                fileTranspiler.prototypeMode = false
            }
        }
        val guardMacro = runtimeGuard?.let { if (fileTranspiler.prototypeMode) "${it}_DECLARED" else it }
        val expr = context.expressionTranspiler

        // The function name is resolved by core (passed via the name parameter). An extension's receiver prefix is the
        // emitter's to add, and core stamped the whole free name its call sites are rewritten to (`Box_bump`) on the
        // declaration, overload suffix included. An extension core stamped no name on (an external binding, or a
        // receiver core builds no prefix for, such as a primitive) keeps the name it was given, which its calls use too.
        // Kotlin's `operator fun invoke(...)` maps to C++ `operator()` (must be a member function).
        // An ENUM's companion member (core's ENUM_COMPANION_MEMBER) is a free function beside the enum, `Color_byHex`.
        val enumCompanionOf = element.getUserData(KtoxLoweringPass.ENUM_COMPANION_MEMBER)
        val resolvedName =
            // A COMPANION's invoke is a static the class name calls by name (core spells `Money(3)` as
            // `Money.invoke(3)`); a static `operator()` is not C++.
            // A MEMBER's only: an EXTENSION invoke is the free function its calls name (`V_invoke(v, 1)`), and a free
            // `operator()` is not C++.
            if (name == "invoke" && element.isMemberOperatorInvoke()) {
                "operator()"
            } else {
                enumCompanionOf?.let { "${it}_$name" } ?: element.getUserData(KtoxLoweringPass.EXTENSION_FREE_NAME) ?: name
            }
        val receiverTypeRef = element.receiverTypeReference
        // A COMPANION object's extension (`fun Registry.Companion.reset()`): a C++ companion is its class's statics, and
        // there is no value to pass as the receiver.
        receiverTypeRef?.text?.trim()?.takeIf { '.' in it }?.let { text ->
            val owner = fileTranspiler.resolveSymbols(text.substringBeforeLast('.').substringAfterLast('.'))
                .filterIsInstance<org.jetbrains.kotlin.psi.KtClass>().firstOrNull()
            val companion = text.substringAfterLast('.')
            if (owner != null && owner.companionObjects.any { (it.name ?: "Companion") == companion }) {
                throw com.isycat.ktox.core.KtoxUnsupportedException(
                    "ktox-cpp: '${element.name}' extends a companion object ($text, ${element.containingKtFile.name}). A C++ " +
                        "companion is its class's static members, and there is no companion value to pass as the " +
                        "receiver. Declare the function inside the companion instead.",
                )
            }
        }
        val params =
            if (receiverTypeRef != null) {
                // A function declared ahead carries its defaults THERE; C++ takes them once.
                fileTranspiler.buildExtensionParamList(element, withDefaults = !fileTranspiler.isPrototyped(element))
            } else {
                // A function declared ahead carries its defaults THERE; C++ takes them once.
                fileTranspiler.buildParamList(element, withDefaults = !fileTranspiler.isPrototyped(element))
            }
        val templateLine = fileTranspiler.buildTemplateParams(element.typeParameters)

        guardMacro?.let {
            writer.line("#ifndef $it")
            writer.line("#define $it")
        }
        if (templateLine != null) {
            writer.line(templateLine)
        }

        // For extension functions, `this` in the body refers to the `self` receiver parameter.
        // We also wrap the context so nested dispatches (e.g. CppBinaryExpressionTranspiler) use bodyExpr.
        val bodyExpr =
            if (receiverTypeRef != null) {
                // A reference-classified receiver binds `self` to a shared_ptr → member access `->`.
                val selfIsPointer =
                    !receiverTypeRef.text.trim().endsWith("?") &&
                        fileTranspiler.typeModel.isPointer(receiverTypeRef.text)
                CppExpressionTranspiler(
                    writer,
                    expr.getOwnerClass(),
                    fileTranspiler,
                    receiverAlias = "self",
                    receiverAliasIsPointer = selfIsPointer,
                )
            } else {
                expr
            }
        val bodyCtx = if (receiverTypeRef != null) context.makeInner(writer, bodyExpr) else context

        val ownerClass = element.parent?.parent as? KtClass
        // Check if the function is declared inside a companion object (yields static C++ method).
        val isInCompanion = (element.parent?.parent as? KtObjectDeclaration)?.isCompanion() == true && enumCompanionOf == null
        val ownerIsAbstract =
            ownerClass?.hasModifier(KtTokens.ABSTRACT_KEYWORD) == true ||
                ownerClass?.hasModifier(KtTokens.SEALED_KEYWORD) == true
        val ownerIsOpen = ownerClass?.hasModifier(KtTokens.OPEN_KEYWORD) == true
        val funcIsOpen = element.hasModifier(KtTokens.OPEN_KEYWORD)
        val funcIsAbstract = element.hasModifier(KtTokens.ABSTRACT_KEYWORD)
        val funcIsOverride = element.hasModifier(KtTokens.OVERRIDE_KEYWORD)
        // An object's member - a literal's or a named object's - overrides its supertype's as a class's does: virtual,
        // with its return type spelled (`auto` cannot be virtual, and an override's type must match the base's - a Unit
        // override went out as `auto`, and so did a named object's `override fun name() = "square"`).
        val literalOwner = (element.parent?.parent as? KtObjectDeclaration)?.takeIf { !it.isCompanion() }
        val needsVirtual =
            (ownerClass != null || literalOwner != null) &&
                (ownerIsAbstract || ownerIsOpen || funcIsOpen || funcIsAbstract || funcIsOverride)
        val isAbstractMethod =
            ownerClass != null &&
                (funcIsAbstract || (ownerIsAbstract && element.bodyExpression == null))

        // A virtual member spells its return type: `auto` cannot be virtual, and an override's type must match the
        // base's. A member declared without one takes the type the frontend inferred (core's INFERRED_RETURN_TYPE).
        // A function declared ahead of its definition spells it too, identically in both.
        val returnType =
            if (needsVirtual || fileTranspiler.prototypeMode || fileTranspiler.isPrototyped(element)) {
                fileTranspiler.resolvedReturnType(element)
            } else {
                fileTranspiler.buildReturnType(element)
            }
        // Build function qualifier prefix: static, inline, virtual, etc.
        // `[[noreturn]]` is emitted as a leading attribute for functions returning Nothing.
        val isNoReturn = element.typeReference?.text?.trim() == "Nothing"
        val modifiers =
            buildList {
                if (isInCompanion) add("static")
                if (element.hasModifier(KtTokens.INLINE_KEYWORD) || enumCompanionOf != null) add("inline")
                if (needsVirtual) add("virtual")
            }.joinToString(" ")
        val noReturnAttr = if (isNoReturn) "[[noreturn]] " else ""
        val funcSig = if (modifiers.isNotEmpty()) "$noReturnAttr$modifiers $returnType $resolvedName($params)" else "$noReturnAttr$returnType $resolvedName($params)"
        if (fileTranspiler.prototypeMode) {
            writer.line("$funcSig;")
            guardMacro?.let { writer.line("#endif") }
            writer.line()
            fileTranspiler.markPrototyped(element)
            return
        }

        // `d.invoke(4)`, `p?.invoke()`, `D::invoke` name the operator by its Kotlin name: a class with an operator invoke
        // answers to it too, forwarding to its `operator()`. One template for every overload, written beside the first.
        if (resolvedName == "operator()" &&
            element.containingClassOrObject?.body?.functions?.firstOrNull { it.isMemberOperatorInvoke() } == element
        ) {
            writer.line("template <typename... A> auto invoke(A&&... a) -> decltype((*this)(std::forward<A>(a)...)) {")
            writer.line("    return (*this)(std::forward<A>(a)...);")
            writer.line("}")
            writer.line("template <typename... A> auto invoke(A&&... a) const -> decltype((*this)(std::forward<A>(a)...)) {")
            writer.line("    return (*this)(std::forward<A>(a)...);")
            writer.line("}")
        }

        // An inner class's member dereferences the outer, complete only after it (core's INNER_CLASS_OUTER;
        // CppFileTranspiler.deferDefinition): declared here, defined after the outer, `inline` as a header's definition
        // is. A generic member, an extension and an abstract one stay where they are.
        val outOfLineOwner = fileTranspiler.outOfLineOwner
        val outOfLineAfter = fileTranspiler.outOfLineAfter
        if (outOfLineOwner != null && outOfLineAfter != null && element.bodyExpression != null &&
            element.typeParameters.isEmpty() && receiverTypeRef == null
        ) {
            writer.line("$funcSig;")
            writer.line()
            val out = CppWriter()
            val outExpr = CppExpressionTranspiler(out, expr.getOwnerClass(), fileTranspiler)
            val outCtx = context.makeInner(out, outExpr)
            val definition = "${noReturnAttr}inline $returnType $outOfLineOwner::$resolvedName(${fileTranspiler.buildParamList(element, withDefaults = false)})"
            out.beginBlock(definition)
            fileTranspiler.writeCalleeDefaults(element, out, outExpr, outCtx)
            when (val body = element.bodyExpression) {
                is KtBlockExpression -> outExpr.transpileBlock(body, outCtx)
                else -> out.line("return ${outExpr.asExpression(body!!, outCtx)};")
            }
            out.endBlock()
            out.line()
            fileTranspiler.deferDefinition(outOfLineAfter, out.toString())
            return
        }
        // A rule core wrote into this file ([KtoxLoweringPass.SYNTHESIZED_DECLARATION]) is in EVERY file that needs
        // it, and a C++ header is included rather than loaded once: two such headers in one translation unit are two
        // definitions of the same function, which is an error. A guard makes the second one a no-op. lua and JS load
        // a module once and need none. Only a TOP-LEVEL rule, and by its package: a data class's synthesized
        // `toString` is a MEMBER core wrote the same way, and the guard hid every data class's toString after the
        // first in a translation unit (the second printed its type name and address), and a rule of one package
        // hid the same rule in another's namespace.
        val guard =
            element.getUserData(KtoxLoweringPass.SYNTHESIZED_DECLARATION) == true &&
                element.parent is org.jetbrains.kotlin.psi.KtFile
        val guardName =
            "KTOX_RULE_" +
                (element.containingKtFile.packageFqName.asString() + "_" + resolvedName)
                    .uppercase()
                    .replace(Regex("[^A-Z0-9_]"), "_")
        if (guard) {
            writer.line("#ifndef $guardName")
            writer.line("#define $guardName")
        }

        when (val body = element.bodyExpression) {
            is KtBlockExpression -> {
                writer.beginBlock(funcSig)
                fileTranspiler.writeCalleeDefaults(element, writer, bodyExpr, bodyCtx)
                bodyExpr.transpileBlock(body, bodyCtx)
                writer.endBlock()
            }

            null -> {
                if (isAbstractMethod) {
                    writer.line("$funcSig = 0;")
                } else {
                    writer.line("$funcSig;")
                }
            }

            else -> {
                writer.beginBlock(funcSig)
                fileTranspiler.writeCalleeDefaults(element, writer, bodyExpr, bodyCtx)
                writer.line("return ${bodyExpr.asExpression(body, bodyCtx)};")
                writer.endBlock()
            }
        }
        if (guard) writer.line("#endif")
        guardMacro?.let { writer.line("#endif") }
        writer.line()
    }

    /**
     * The macro guarding a function of the Kotlin-written runtime declared into a file (KtoxKotlinRuntime.DECLARED), by
     * its package, emitted name and parameter types - null for any other function.
     */
    private fun runtimeDeclarationGuard(
        element: KtNamedFunction,
        name: String,
    ): String? {
        if (element.getUserData(com.isycat.ktox.core.KtoxKotlinRuntime.DECLARED) != true || element.parent !is org.jetbrains.kotlin.psi.KtFile) return null
        val parameters =
            (listOfNotNull(element.receiverTypeReference?.text) + element.valueParameters.map { it.typeReference?.text.orEmpty() })
                .joinToString(",")
        val signature = Integer.toHexString((name + "(" + parameters + ")").hashCode())
        return ("KTOX_RUNTIME_" + element.containingKtFile.packageFqName.asString() + "_" + name + "_" + signature)
            .uppercase()
            .replace(Regex("[^A-Z0-9_]"), "_")
    }
}

/**
 * A member `operator fun invoke` C++ declares as its `operator()`: not an extension's, nor a companion's static. An
 * override without the keyword is one too (core's OPERATOR_MEMBER: the modifier is inherited).
 */
internal fun KtNamedFunction.isMemberOperatorInvoke(): Boolean =
    name == "invoke" &&
        receiverTypeReference == null &&
        (hasModifier(KtTokens.OPERATOR_KEYWORD) || getUserData(KtoxLoweringPass.OPERATOR_MEMBER) == true) &&
        (containingClassOrObject as? org.jetbrains.kotlin.psi.KtObjectDeclaration)?.isCompanion() != true
