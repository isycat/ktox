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

        // An ENUM's companion property (core's ENUM_COMPANION_MEMBER) is a free variable beside the enum, `Color_DEFAULT`:
        // an enum class has no statics.
        element.getUserData(com.isycat.ktox.core.KtoxLoweringPass.ENUM_COMPANION_MEMBER)?.let { enumName ->
            if (element.getter?.bodyExpression != null || element.isLazyDelegate()) return@let
            val name = element.name ?: return
            val type =
                element.typeReference?.text?.let { fileTranspiler.mapType(it) }
                    ?: if (element.initializer is KtStringTemplateExpression) "std::string" else "auto"
            val init = element.initializer?.let { " = ${outsideEveryFunction(expr.asExpression(it, context), type)}" } ?: ""
            writer.line("inline ${if (element.isVar) "" else "const "}$type ${enumName}_$name$init;")
            writer.line()
            return
        }

        if (owner != null) {
            // Member properties are declared as fields in CppClassTranspiler.
            // Only emit static initializers for object/companion declarations.
            val isStatic = element.parent?.parent is KtObjectDeclaration
            if (isStatic && element.initializer != null) {
                val name = element.name ?: return
                // A string-literal VAR deduces `const char*` under auto — no `+=`, no
                // std::string reassignment. A constexpr VAL keeps auto: std::string is not
                // constexpr-constructible under C++17 and const char* reads fine.
                // A String VAL is a std::string as well: under auto a string literal deduced `const char*`, and a
                // concatenation another initializer started from it (`Labels.name + ":"`) added two pointers.
                val type =
                    element.typeReference?.text?.let { fileTranspiler.mapType(it) }
                        ?: if (element.initializer is KtStringTemplateExpression) {
                            "std::string"
                        } else {
                            "auto"
                        }
                // C++17: a val with a LITERAL initializer → `static constexpr`; a var, or a val holding a runtime
                // value (a list, a map, an object, a std::string) → `static inline`: those types are not literal
                // types, and a constexpr of one did not compile.
                val literal = element.initializer is org.jetbrains.kotlin.psi.KtConstantExpression
                val staticKw = if (element.isVar || !literal) "static inline" else "static constexpr"
                writer.line("$staticKw $type $name = ${outsideEveryFunction(expr.asExpression(element.initializer!!, context), type)};")
                writer.line()
            }
            // An object/companion `by lazy` is a STATIC slot + getter — the accessor shape every
            // read site calls (`Registry::getSlots()`, and through `instance().getX()` for a
            // singleton, since a static member is callable via an instance). No branch matched a
            // static lazy before, so the property emitted NOTHING and the first read was a loud
            // compile error — the cpp face of the JS #133 hole.
            if (isStatic && element.isLazyDelegate()) {
                val name = element.name ?: return
                // The value's type core read off the lambda (LAZY_VALUE_TYPE) when none is declared: `std::optional<auto>`
                // is not C++, and a getter returning `auto` cannot be called before its definition.
                val type =
                    (element.typeReference?.text ?: element.getUserData(com.isycat.ktox.core.KtoxLoweringPass.LAZY_VALUE_TYPE))
                        ?.let { fileTranspiler.mapType(it) } ?: "auto"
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
            // A CLASS member's accessors are CppClassTranspiler's; an object's or companion's are emitted
            // here, over the static field above.
            if (isStatic) transpileStaticAccessors(element, nativeGetName, nativeSetName, expr, context, writer, fileTranspiler)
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
            val type =
                element.getUserData(com.isycat.ktox.core.KtoxLoweringPass.LAZY_VALUE_TYPE)?.takeIf { element.typeReference == null }
                    ?.let { fileTranspiler.mapType(it) } ?: type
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
            writer.line("$keyword$type $name = ${outsideEveryFunction(expr.asExpression(init, context), type)};")
        } else {
            writer.line("$keyword$type $name;")
        }
        writer.line()
    }

    /**
     * [rendered], an initializer outside every function - a top-level property's, an object's or a companion's static
     * one - of a property typed [type]. C++ lets a lambda there capture nothing at all, and every lambda this target
     * writes captures (`[&]`), so `val doubled = xs.map { it * 2 }` at the top of a file did not compile. Such an
     * initializer is evaluated in a lambda of its own that captures nothing, where the lambdas inside it are local ones.
     */
    private fun outsideEveryFunction(
        rendered: String,
        type: String,
    ): String {
        if ("[&]" !in rendered && "[=]" !in rendered) return rendered
        val arrow = if (type == "auto") "" else " -> $type"
        return "[]()$arrow {\nreturn $rendered;\n}()"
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
    /**
     * An object's or companion's property accessors: STATIC members over the static field the property is
     * stored in (`Cfg::instance().getY()` and `Host::getY()` both reach a static) - a bodied accessor under
     * its own name, and a `@get:/@set:NativeName` accessor over the field when it has no body. The twin of
     * the class emitter's, which never ran for an object: `var y = "a"; get() = field + "?"` in an object
     * compiled to the field alone, and every read site's `getY()` was a compile error. While a body
     * renders, `field` names that static field (see [CppFileTranspiler.plainStoredProperties]).
     */
    private fun transpileStaticAccessors(
        element: KtProperty,
        nativeGetName: String?,
        nativeSetName: String?,
        expr: CppExpressionTranspiler,
        context: TranspilerContext,
        writer: CppWriter,
        fileTranspiler: CppFileTranspiler,
    ) {
        val name = element.name ?: return
        val declaredType = element.typeReference?.text?.let { fileTranspiler.mapType(it) }
        // A deduced return type is C++14; a deduced PARAMETER is not, so a setter of a property whose
        // type Kotlin infers takes the field's own type.
        val getterType = declaredType ?: "auto"
        val setterType = declaredType ?: "decltype($name)"
        val capName = name.replaceFirstChar { it.uppercaseChar() }
        val getterName = nativeGetName ?: "get$capName"
        val setterName = nativeSetName ?: "set$capName"
        val getter = element.getter
        val setter = element.setter
        val hasBackingField = getter?.bodyExpression == null && !element.isLazyDelegate()
        val outerPlainStored = fileTranspiler.plainStoredProperties
        fileTranspiler.plainStoredProperties = outerPlainStored + name
        try {
            if (getter?.bodyExpression != null) {
                val body = getter.bodyExpression!!
                writer.beginBlock("static $getterType $getterName()")
                if (body is KtBlockExpression) {
                    expr.transpileBlock(body, context)
                } else {
                    writer.line("return ${expr.asExpression(body, context)};")
                }
                writer.endBlock()
                writer.line()
            } else if (nativeGetName != null && hasBackingField) {
                writer.beginBlock("static $getterType $getterName()")
                writer.line("return $name;")
                writer.endBlock()
                writer.line()
            }
            if (element.isVar && setter?.bodyExpression != null) {
                val body = setter.bodyExpression!!
                val paramName = setter.parameter?.name ?: "value"
                writer.beginBlock("static void $setterName($setterType $paramName)")
                if (body is KtBlockExpression) {
                    expr.transpileBlock(body, context)
                } else {
                    writer.line("${expr.asExpression(body, context)};")
                }
                writer.endBlock()
                writer.line()
            } else if (element.isVar && nativeSetName != null && hasBackingField) {
                writer.beginBlock("static void $setterName($setterType value)")
                writer.line("$name = value;")
                writer.endBlock()
                writer.line()
            }
        } finally {
            fileTranspiler.plainStoredProperties = outerPlainStored
        }
    }

    /**
     * The free function an extension property's getter is, SPELLED: `int32_t Medal_score(Medal self)`, with the type the
     * property declares or the frontend inferred (core's INFERRED_PROPERTY_TYPE). Null where no type can be spelled, or
     * the property is generic: a prototype cannot deduce.
     */
    fun extensionPropertyGetterSignature(
        element: KtProperty,
        fileTranspiler: CppFileTranspiler,
    ): String? {
        val receiverTypeRef = element.receiverTypeReference ?: return null
        if (element.typeParameters.isNotEmpty()) return null
        val type =
            element.typeReference?.text?.let { fileTranspiler.mapType(it) }
                ?: element.getUserData(com.isycat.ktox.core.KtoxLoweringPass.INFERRED_PROPERTY_TYPE)?.let { fileTranspiler.mapType(it) }
                ?: return null
        val prefix = element.declaredExtensionReceiverPrefix() ?: fileTranspiler.stdlibExtensionPrefix(element)
        val emittedName = element.declaredNativeName() ?: element.name ?: return null
        return "$type ${prefix}_$emittedName(${fileTranspiler.mapType(receiverTypeRef.text)} self)"
    }

    private fun transpileExtensionPropertyGetter(
        element: KtProperty,
        type: String,
        expr: CppExpressionTranspiler,
        context: TranspilerContext,
        writer: CppWriter,
        fileTranspiler: CppFileTranspiler,
    ): Boolean {
        val receiverTypeRef = element.receiverTypeReference ?: return false
        // A receiver the standard library owns gets this target's own prefix (the read site composes the same).
        val prefix = element.declaredExtensionReceiverPrefix() ?: fileTranspiler.stdlibExtensionPrefix(element)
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
        // A GENERIC extension property (`val <T> List<T>.second: T`) is a template over its type parameters.
        fileTranspiler.buildTemplateParams(element.typeParameters)?.let { writer.line(it) }
        // One declared ahead of its definition (CppFileTranspiler.emitPrototypesFor) spells the same signature.
        val signature =
            if (fileTranspiler.isPrototyped(element)) {
                extensionPropertyGetterSignature(element, fileTranspiler) ?: "$type ${prefix}_$emittedName($receiverType self)"
            } else {
                "$type ${prefix}_$emittedName($receiverType self)"
            }
        writer.beginBlock(signature)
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
