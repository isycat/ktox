package com.isycat.ktox.lua.transpiler

import com.isycat.ktox.core.KtClassTranspiler
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.KotlinInfix
import com.isycat.ktox.core.nativeName
import org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtAnonymousInitializer
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtInitializerList
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtObjectDeclaration
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtSuperTypeCallEntry

/**
 * Handles standard metatable-based Lua class transpilation.
 */
object LuaClassTranspiler : KtClassTranspiler {
    /**
     * Maps Kotlin binary operator method names to their Lua metamethod names.
     * All of these are emitted as `function(a, b) return a:METHOD(b) end`.
     *
     * To add support for a new binary operator metamethod, add an entry here.
     */
    private val BINARY_OPERATOR_METAMETHODS: Map<String, String> =
        mapOf(
            "plus" to "__add",
            "minus" to "__sub",
            "times" to "__mul",
            "div" to "__div",
            "rem" to "__mod",
            KotlinInfix.EQUALS to "__eq",
            KotlinInfix.RANGE_TO to "__concat",
        )

    /**
     * Maps Kotlin unary operator method names to their Lua metamethod names.
     * All of these are emitted as `function(a) return a:METHOD() end`.
     *
     * To add support for a new unary operator metamethod, add an entry here.
     */
    private val UNARY_OPERATOR_METAMETHODS: Map<String, String> =
        mapOf(
            KotlinInfix.UNARY_PLUS to "__add", // Not really supported as unary in Lua < 5.4 but used by some patterns
            KotlinInfix.UNARY_MINUS to "__unm",
            KotlinInfix.TO_STRING to "__tostring",
        )

    override fun transpileClassDeclaration(
        cls: KtClass,
        context: TranspilerContext,
    ) {
        val writer = context.writer
        val name = cls.name ?: return
        val superTypes = cls.superTypeListEntries
        val superClass =
            superTypes
                .filterIsInstance<KtSuperTypeCallEntry>()
                .firstOrNull()
                ?.typeReference
                ?.text
                ?.substringBefore("(")

        // Class table setup — global (no local) so the class can be required from other files
        if (superClass != null) {
            writer.line("$name = setmetatable({}, {__index = $superClass})")
        } else {
            writer.line("$name = {}")
        }
        writer.line("$name.__index = $name")

        // Operator metamethods (e.g. __add, __sub) for any `operator fun` in the class.
        emitOperatorMetamethods(cls, name, context)
        writer.line()

        // Constructor — emitted as ClassName:new(...)
        val ctor = cls.primaryConstructor
        val ctorParams = ctor?.valueParameters ?: emptyList()
        val paramNames = ctorParams.joinToString(", ") { it.name ?: "_" }

        writer.beginBlock("function $name:new($paramNames)")
        if (superClass != null) {
            val superArgs =
                superTypes
                    .filterIsInstance<KtSuperTypeCallEntry>()
                    .firstOrNull()
                    ?.valueArgumentList
                    ?.arguments
                    ?.joinToString(", ") { context.expression(it.getArgumentExpression()) }
                    ?: ""
            writer.line("local self = $superClass:new($superArgs)")
            writer.line("setmetatable(self, $name)")
        } else {
            writer.line("local self = setmetatable({}, $name)")
        }

        // Property backing fields from constructor parameters
        for (param in ctorParams) {
            if (param.hasValOrVar()) {
                writer.line("self.${param.name} = ${param.name}")
            }
        }

        // Primary constructor body (init block) and non-constructor, non-function member properties

        cls.body?.declarations?.forEach { decl ->
            when (decl) {
                is KtAnonymousInitializer -> {
                    // Expand init {} block inline into the constructor body
                    val expressionTranspiler = context.expressionTranspiler as? LuaExpressionTranspiler
                    (decl.body as? org.jetbrains.kotlin.psi.KtBlockExpression)?.let { block ->
                        expressionTranspiler?.transpileBlock(block, context)
                    }
                }

                is KtProperty -> {
                    val isLazyDelegate = decl.delegate?.expression?.let {
                        (it as? KtCallExpression)?.calleeExpression?.text == "lazy"
                    } == true
                    if (isLazyDelegate) {
                        // `by lazy` → emit hidden backing field for lazy caching
                        writer.line("self.__${decl.name}_lazy = nil")
                    } else if (!decl.isLocal && decl.getter?.bodyExpression != null) {
                        // Property with explicit getter has no backing field in the instance table
                    } else if (!decl.isLocal && decl.initializer != null) {
                        writer.line("self.${decl.name} = ${context.expression(decl.initializer)}")
                    } else if (!decl.isLocal) {
                        writer.line("self.${decl.name} = nil")
                    }
                }
            }
        }

        writer.line("return self")
        writer.endBlock()
        writer.line()

        // Members (methods, properties, companion objects, etc.)
        cls.body?.let { body ->
            for (member in body.declarations) {
                if (member is KtNamedFunction || member is KtProperty || member is KtObjectDeclaration ||
                    member is KtClass
                ) {
                    // Filter out properties that were already handled in constructor
                    // But we still need to transpile their accessors if any.
                    // LuaFileTranspiler.transpilePropertyAccessors handles this.
                    context.transpileDefault(member)
                }
            }
        }

        // Data class: auto-generate equals(), toString(), copy(), componentN()
        if (cls.isData()) {
            emitDataClassMethods(cls, name, ctorParams, context)
        }

        writer.line()
    }

    private fun emitOperatorMetamethods(
        cls: KtClass,
        className: String,
        context: TranspilerContext,
    ) {
        val writer = context.writer
        val funcs =
            cls.body?.declarations?.filterIsInstance<KtNamedFunction>()?.filter { func ->
                func.hasModifier(KtTokens.OPERATOR_KEYWORD) ||
                    (
                        func.hasModifier(KtTokens.OVERRIDE_KEYWORD) &&
                            (func.name == KotlinInfix.TO_STRING || func.name == KotlinInfix.EQUALS || func.name == KotlinInfix.HASH_CODE)
                    )
            } ?: return

        var hasGetOperator = false
        for (func in funcs) {
            val funcName = func.nativeName() ?: func.name ?: continue
            val binaryMeta = BINARY_OPERATOR_METAMETHODS[funcName]
            val unaryMeta = UNARY_OPERATOR_METAMETHODS[funcName]
            when {
                binaryMeta != null -> {
                    writer.line("$className.$binaryMeta = function(a, b) return a:$funcName(b) end")
                }

                unaryMeta != null -> {
                    writer.line("$className.$unaryMeta = function(a) return a:$funcName() end")
                }

                funcName == "compareTo" -> {
                    writer.line("$className.__lt = function(a, b) return a:$funcName(b) < 0 end")
                    writer.line("$className.__le = function(a, b) return a:$funcName(b) <= 0 end")
                }

                funcName == KotlinInfix.INVOKE -> {
                    writer.line("$className.__call = function(a, ...) return a:$funcName(...) end")
                }

                funcName == "get" -> {
                    hasGetOperator = true
                }

                funcName == "set" -> {
                    writer.line("$className.__newindex = function(obj, k, v) obj:$funcName(k, v) end")
                }
            }
        }

        if (hasGetOperator) {
            writer.line("$className.__index = function(obj, key)")
            writer.line("    local v = rawget($className, key)")
            writer.line("    if v ~= nil then return v end")
            writer.line("    return obj:get(key)")
            writer.line("end")
        }
    }

    private fun emitDataClassMethods(
        cls: KtClass,
        name: String,
        ctorParams: List<KtParameter>,
        context: TranspilerContext,
    ) {
        val writer = context.writer
        val definedMethods =
            cls.body
                ?.declarations
                ?.filterIsInstance<KtNamedFunction>()
                ?.mapNotNull { it.name }
                ?.toSet()
                ?: emptySet()
        val fields = ctorParams.mapNotNull { it.name }

        // equals()
        if (KotlinInfix.EQUALS !in definedMethods) {
            writer.beginBlock("function $name:equals(other)")
            if (fields.isEmpty()) {
                writer.line("return true")
            } else {
                val checks = fields.joinToString(" and ") { "self.$it == other.$it" }
                writer.line("return $checks")
            }
            writer.endBlock()
            writer.line("$name.__eq = function(a, b) return a:equals(b) end")
        }

        // toString()
        if (KotlinInfix.TO_STRING !in definedMethods) {
            writer.beginBlock("function $name:toString()")
            if (fields.isEmpty()) {
                writer.line("return \"$name()\"")
            } else {
                val parts = fields.joinToString(" .. \", \" .. ") { "\"$it=\" .. tostring(self.$it)" }
                writer.line("return \"$name(\" .. $parts .. \")\"")
            }
            writer.endBlock()
            writer.line("$name.__tostring = function(a) return a:toString() end")
        }

        // copy()
        if (KotlinInfix.COPY !in definedMethods) {
            val params = ctorParams.joinToString(", ") { it.name ?: "_" }
            writer.beginBlock("function $name:copy($params)")
            for (param in ctorParams) {
                val pName = param.name ?: "_"
                writer.line("if $pName == nil then $pName = self.$pName end")
            }
            val args = ctorParams.joinToString(", ") { it.name ?: "_" }
            writer.line("return $name:new($args)")
            writer.endBlock()
        }

        // componentN()
        for ((index, param) in ctorParams.withIndex()) {
            val compName = "component${index + 1}"
            if (compName !in definedMethods) {
                writer.beginBlock("function $name:$compName()")
                writer.line("return self.${param.name}")
                writer.endBlock()
            }
        }
    }

    override fun transpileInterfaceDeclaration(
        iface: KtClass,
        context: TranspilerContext,
    ) {
        val writer = context.writer
        val name = iface.name ?: return
        writer.line("-- Interface: $name")
        writer.line("local $name = {}")
        writer.line("$name.__index = $name")
        writer.line()

        iface.body?.let { body ->
            for (member in body.declarations) {
                when (member) {
                    is KtNamedFunction -> {
                        val funcName = member.name ?: continue
                        val params = member.valueParameters.joinToString(", ") { it.name ?: "_" }
                        writer.line("function $name:$funcName($params) end")
                    }

                    is KtProperty -> {
                        // Default stub getter/setter
                        val getterName =
                            member.nativeName("get") ?: member.nativeName()
                                ?: "get${(member.name ?: "").replaceFirstChar { it.uppercaseChar() }}"
                        writer.line("function $name:$getterName() end")
                    }

                    else -> {}
                }
            }
        }
        writer.line()
    }

    override fun transpileEnumClassDeclaration(
        enum: KtClass,
        context: TranspilerContext,
    ) {
        val writer = context.writer
        val name = enum.name ?: return
        writer.line("local $name = {}")
        writer.line()

        enum.body?.enumEntries?.forEach { entry ->
            val kotlinName = entry.name ?: return@forEach
            val nativeName = entry.nativeName() ?: kotlinName

            // Enum entries may carry constructor arguments, e.g. `INVALID(0)`.
            // Navigate explicitly through KtInitializerList -> KtSuperTypeCallEntry
            // to avoid accidentally picking up a KtValueArgumentList belonging to
            // an annotation like @NativeName("...") on the same entry.
            val firstArgExpression =
                PsiTreeUtil
                    .getChildOfType(entry, KtInitializerList::class.java)
                    ?.children
                    ?.filterIsInstance<KtSuperTypeCallEntry>()
                    ?.firstOrNull()
                    ?.valueArgumentList
                    ?.arguments
                    ?.firstOrNull()
                    ?.getArgumentExpression()

            val value =
                if (firstArgExpression is KtExpression) {
                    context.expression(firstArgExpression)
                } else {
                    "\"$nativeName\""
                }

            writer.line("$name.$kotlinName = $value")
        }
        writer.line()
    }

    override fun transpileConstructorCall(
        call: KtCallExpression,
        context: TranspilerContext,
    ): String {
        val callee = call.calleeExpression?.text ?: return ""
        val args =
            call.valueArguments.joinToString(", ") {
                context.expression(it.getArgumentExpression())
            }
        return "$callee:new($args)"
    }
}
