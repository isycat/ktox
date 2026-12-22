package com.isycat.ktox.lua.transpiler

import com.isycat.ktox.core.isLazyDelegate
import com.isycat.ktox.core.KotlinInfix
import com.isycat.ktox.core.KtArgumentReorderer
import com.isycat.ktox.core.KtoxAnalysis
import com.isycat.ktox.core.KtClassTranspiler
import com.isycat.ktox.core.enumEntryArgument
import com.isycat.ktox.core.enumEntryValue
import com.isycat.ktox.core.PropertyAccessInfo
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.declaredExtensionFreeName
import com.isycat.ktox.core.declaredNativeName
import com.isycat.ktox.core.memberOverloadSuffix
import com.isycat.ktox.core.enumCompanionProperties
import com.isycat.ktox.core.externInterfaceDefaultFreeName
import com.isycat.ktox.core.externInterfaceDefaultMembers
import com.isycat.ktox.core.fieldComparesStructurally
import com.isycat.ktox.core.nestedClassifiers
import com.isycat.ktox.core.resolveNativeName
import org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtAnonymousInitializer
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtInitializerList
import org.jetbrains.kotlin.psi.KtNamedFunction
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
            // NOTE: Kotlin's `unaryPlus` (`+x`) has no Lua metamethod — Lua has no unary-plus operator,
            // and mapping it to `__add` was wrong (that is the *binary* `+` metamethod, so it collided
            // with a real `plus` operator). A `unaryPlus` operator therefore stays a normal method, and
            // a `+x` expression lowers to identity `x` (see LuaExpressionTranspiler.transpilePrefix).
            KotlinInfix.UNARY_MINUS to "__unm",
            KotlinInfix.TO_STRING to "__tostring",
        )

    /**
     * `Base:new(<args>)` for [decl]'s super-constructor call, or null when it has none.
     *
     * Named and partial arguments land in the BASE's declared slots: source order is not the base's
     * parameter order, and joining by it binds the wrong values (KTOX-ISSUES #14).
     */
    fun superConstructorCall(
        decl: KtClassOrObject,
        context: TranspilerContext,
    ): String? {
        val entry = decl.superTypeListEntries.filterIsInstance<KtSuperTypeCallEntry>().firstOrNull() ?: return null
        // Generic arguments strip — `object X : Base<Int>(1)` otherwise emits `Base<Int>:new(1)`,
        // which is not lua.
        val base = entry.typeReference?.text?.substringBefore("(")?.substringBefore("<")?.trim() ?: return null
        val rawArgs = entry.valueArgumentList?.arguments.orEmpty()
        val superParamNames =
            (context.expressionTranspiler.resolveSourceSymbol(base) as? KtClass)
                ?.primaryConstructor
                ?.valueParameters
                ?.map { it.name }
                .orEmpty()
        val ordered =
            if (superParamNames.isNotEmpty() && rawArgs.isNotEmpty()) {
                KtArgumentReorderer.reorderValueArguments(rawArgs, superParamNames)
            } else {
                rawArgs.map { it.getArgumentExpression() }
            }
        val args = (context.expressionTranspiler as LuaExpressionTranspiler).renderArguments(ordered.dropLastWhile { it == null }, context)
        return "$base:new($args)"
    }

    override fun transpileClassDeclaration(
        cls: KtClass,
        name: String,
        context: TranspilerContext,
    ) {
        val writer = context.writer
        // A `value class` has NO runtime representation: construction and `.value` reads
        // erase to identity and `is` discriminates by the underlying runtime type (#132) —
        // a boxed table here would disagree with every call site.
        if (cls.hasModifier(KtTokens.VALUE_KEYWORD)) {
            writer.line("-- value class $name (erased to its underlying value)")
            writer.line()
            return
        }
        val superTypes = cls.superTypeListEntries
        val superClass =
            superTypes
                .filterIsInstance<KtSuperTypeCallEntry>()
                .firstOrNull()
                ?.typeReference
                ?.text
                ?.substringBefore("(")

        val emitAnnotations =
            (context as? LuaFileTranspiler.LuaTranspilerContext)?.fileTranspiler?.emitLuaLsAnnotations == true

        // LuaLS @class annotation
        if (emitAnnotations) {
            if (superClass != null) {
                writer.line("---@class $name : $superClass")
            } else {
                writer.line("---@class $name")
            }
            // @field for constructor params with val/var (skip params accessed via native function calls)
            val ctor = cls.primaryConstructor
            val ctorParams = ctor?.valueParameters ?: emptyList()
            for (param in ctorParams) {
                if (param.hasValOrVar()) {
                    if (!shouldEmitConstructorParamBackingField(param)) continue
                    val fieldName = resolveNativeName(param, param.name ?: "") ?: param.name ?: continue
                    val luaType = LuaFileTranspiler.kotlinTypeToLuaLs(param.typeReference?.text)
                    writer.line("---@field $fieldName $luaType")
                }
            }
            // @field for every non-lazy member property the constructor stores (a bodied getter's
            // initialized field included)
            cls.body?.declarations?.filterIsInstance<KtProperty>()?.forEach { prop ->
                if (!prop.isLocal && prop.delegate?.expression?.let {
                        (it as? KtCallExpression)?.calleeExpression?.text == "lazy"
                    } != true &&
                    (prop.getter?.bodyExpression == null || prop.initializer != null)
                ) {
                    val fieldName = resolveNativeName(prop, prop.name ?: "") ?: prop.name ?: return@forEach
                    val luaType = LuaFileTranspiler.kotlinTypeToLuaLs(prop.typeReference?.text)
                    writer.line("---@field $fieldName $luaType")
                }
            }
        }

        // Class table setup — global (no local) so the class can be required from other files
        if (superClass != null) {
            // ktox_extends SELF-HEALS a nil base link: under tolerated require cycles this line
            // can run while the base module is half-loaded (base global still nil), and a plain
            // {__index = base} would freeze that nil in forever — every inherited member then
            // resolves to nil silently (pocket2 #108: BaseCondition was nil when the status
            // classes wired on the CLIENT VM; #259: SideEffect lost FieldEffect's defaults).
            writer.line("$name = setmetatable({}, ktox_extends($superClass, \"$superClass\"))")
        } else {
            writer.line("$name = {}")
        }
        writer.line("$name.__index = $name")
        emitInterfaceMembership(cls, name, context)

        // Operator metamethods (e.g. __add, __sub) for any `operator fun` in the class.
        emitOperatorMetamethods(cls, name, context)
        writer.line()

        // Constructor — emitted as ClassName:new(...)
        val ctor = cls.primaryConstructor
        val ctorParams = ctor?.valueParameters ?: emptyList()
        // A ctor param named `self` must not collide with the emitted instance local
        // (`local self = setmetatable(...)`) — pocket2 #106: `self.self = self` stored the
        // INSTANCE in the field. A vararg that is last takes lua's `...`, as a function's does (a vararg followed by
        // other parameters arrives packed by core).
        val paramNames =
            ctorParams.joinToString(", ") { if (it.isVarArg && it === ctorParams.last()) "..." else luaSafeLocalName(it.name ?: "_", it) }

        // A class declaring indexed operator get/set gets __index/__newindex metamethods
        // (emitOperatorMetamethods). Lua metamethods fire on MISSING keys, so the ctor's own
        // first-write-per-field inits would be trapped (obj:set(...) before the backing field
        // exists recursed forever). Build the instance on a ctor-safe metatable — methods
        // reachable through a plain __index table, no operator metamethods — and arm the real
        // class metatable only at `return self`, when every field exists.
        val hasIndexedOperators =
            cls.body
                ?.declarations
                ?.filterIsInstance<org.jetbrains.kotlin.psi.KtNamedFunction>()
                ?.any {
                    it.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.OPERATOR_KEYWORD) &&
                        (it.name == "get" || it.name == "set")
                } == true
        writer.beginBlock("function $name:new($paramNames)")
        // Default-value expressions and super-call arguments run BEFORE `self` exists, so sibling
        // ctor params must render as bare locals, not `self.<member>`. Use a context whose expression
        // transpiler knows the ctor param names (see LuaExpressionTranspiler.constructorParamLocals).
        val luaContext = context as? LuaFileTranspiler.LuaTranspilerContext
        val ctorContext =
            luaContext?.fileTranspiler?.let { ft ->
                val ctorExpr =
                    ft.makeExpression(cls).also {
                        it.constructorParamLocals = ctorParams.mapNotNull { p -> p.name }.toSet()
                    }
                luaContext.makeInner(writer, ctorExpr) as LuaFileTranspiler.LuaTranspilerContext
            } ?: context
        // Kotlin default values: an omitted (nil) argument takes its declared default, exactly
        // as in a transpiled function body — callers pass explicit nils for skipped slots — and a
        // vararg gathers its arguments as a function body's does.
        val ctorDefaults =
            luaContext
                ?.fileTranspiler
                ?.buildParamDefaults(ctorParams, ctorContext)
                .orEmpty()
        if (ctorDefaults.isNotEmpty()) {
            for (line in ctorDefaults.lines()) writer.line(line)
        }
        if (superClass != null) {
            val rawArgs =
                superTypes
                    .filterIsInstance<KtSuperTypeCallEntry>()
                    .firstOrNull()
                    ?.valueArgumentList
                    ?.arguments
                    .orEmpty()
            // Named/partial arguments must land in the SUPER ctor's declared slots — the old
            // source-order join silently misbound them (KTOX-ISSUES #14). Interior omitted
            // defaults become nil (the super ctor applies its own defaults); trailing ones trim.
            val superParamNames =
                (
                    context.expressionTranspiler.resolveSourceSymbol(superClass)
                        as? KtClass
                )?.primaryConstructor?.valueParameters?.map { it.name }.orEmpty()
            val ordered =
                if (superParamNames.isNotEmpty() && rawArgs.isNotEmpty()) {
                    KtArgumentReorderer.reorderValueArguments(rawArgs, superParamNames)
                } else {
                    rawArgs.map { it.getArgumentExpression() }
                }
            val superArgs =
                (ctorContext.expressionTranspiler as LuaExpressionTranspiler).renderArguments(ordered.dropLastWhile { it == null }, ctorContext)
            writer.line("local self = $superClass:new($superArgs)")
            if (hasIndexedOperators) {
                writer.line("setmetatable(self, {__index = $name})")
            } else {
                writer.line("setmetatable(self, $name)")
            }
        } else {
            if (hasIndexedOperators) {
                writer.line("local self = setmetatable({}, {__index = $name})")
            } else {
                writer.line("local self = setmetatable({}, $name)")
            }
        }

        // The instance is built: what follows, property initializers and `init` blocks, may call its members.
        if (ctorContext !== context) (ctorContext.expressionTranspiler as? LuaExpressionTranspiler)?.constructorSelfExists = true

        // Property backing fields from constructor parameters
        transpileConstructorParamInits(cls, context)

        // Primary constructor body (init block) and non-constructor, non-function member properties.
        // Both run in CONSTRUCTOR scope: a primary-constructor parameter shadows a same-named
        // member there (`var id: String = id` reads the parameter), so they render through the
        // ctor context — the plain one read `self.id` back off the instance, i.e. nil.
        cls.body?.declarations?.forEach { decl ->
            when (decl) {
                is KtAnonymousInitializer -> {
                    ctorContext.transpileDefault(decl)
                }

                is KtProperty -> {
                    val nativeName = resolveNativeName(decl, decl.name ?: "") ?: decl.name ?: ""
                    val isLazyDelegate =
                        decl.delegate?.expression?.let {
                            (it as? KtCallExpression)?.calleeExpression?.text == "lazy"
                        } == true
                    if (isLazyDelegate) {
                        // `by lazy` → emit hidden backing field for lazy caching
                        writer.line("self.__${decl.name}_lazy = nil")
                        writer.line("self.__${decl.name}_lazy_done = false")
                    } else if (!decl.isLocal && decl.initializer != null) {
                        // Kotlin gives a property a backing field exactly when it has an initializer or an
                        // accessor reads `field`, and an initializer without a backing field is a compile
                        // error - so an initializer is ALWAYS stored, a bodied getter beside it or not
                        // (`var y = "a"; get() = field + "?"` read nil at first: the slot was never set).
                        writer.line("${luaDot("self", nativeName)} = ${ctorContext.expression(decl.initializer)}")
                    } else if (!decl.isLocal && decl.getter?.bodyExpression != null) {
                        // A bodied getter without an initializer computes its value; nothing to store.
                    } else if (!decl.isLocal) {
                        writer.line("${luaDot("self", nativeName)} = nil")
                    }
                }
            }
        }

        if (hasIndexedOperators) {
            // Every field now exists: later writes hit present keys and bypass __newindex,
            // so arming the operator metamethods here changes nothing for the ctor's fields.
            writer.line("setmetatable(self, $name)")
        }
        writer.line("return self")
        writer.endBlock()
        writer.line()

        // Members (methods, properties, companion objects, etc.)
        transpileBodyDeclarations(cls, context)

        // Interface DEFAULT methods: interfaces emit no lua of their own, so an implementing
        // class must MATERIALIZE every default-bodied interface method it does not override —
        // otherwise the method is nil on instances (`listener:onBattleEnd(e)` on a listener
        // that only overrides part of BattleEventListener — pocket2 #87). A default provided
        // by the class itself or an ancestor SOURCE class wins.
        emitInterfaceDefaultMembers(cls, name, context)

        // Data class: auto-generate equals(), toString(), copy(), componentN()
        if (cls.isData()) {
            emitDataClassMethods(cls, name, ctorParams, context)
        }

        // The free structural comparer `==` lowers to, for a data class AND for any class that
        // overrides equals — one shape for both, because Kotlin treats them alike.
        if (context.expressionTranspiler.resolution()?.declaresStructuralEquality(cls) == true) {
            emitStructuralComparer(name, context)
        }

        // Non-data classes: ensure __tostring is always set so Lua's tostring() dispatches
        // correctly (including for inherited toString via the __index chain).
        // Classes with `override fun toString()` already get __tostring from emitOperatorMetamethods.
        fun declaresToString(node: KtClassOrObject): Boolean =
            node.body
                ?.declarations
                ?.filterIsInstance<KtNamedFunction>()
                ?.any { it.hasModifier(KtTokens.OVERRIDE_KEYWORD) && it.name == KotlinInfix.TO_STRING }
                ?: false
        // The SUPERCLASS chain counts, not just this class's body. A subclass of a class that
        // overrides toString got the fqn fallback written onto it, and a lua method shadows the
        // base's through the __index chain — so `Derived()` printed "Derived" where Kotlin prints
        // whatever Base said, and the override the author wrote was unreachable from every subclass.
        var superClassDeclaresToString = false
        run {
            var current: KtClassOrObject? = cls
            val walked = mutableSetOf<String>()
            while (current != null) {
                val superName =
                    current.superTypeListEntries
                        .filterIsInstance<KtSuperTypeCallEntry>()
                        .firstOrNull()
                        ?.typeReference
                        ?.text
                        ?.substringBefore('(')
                        ?.substringBefore('<')
                        ?.trim()
                current =
                    superName
                        ?.takeIf { walked.add(it) }
                        ?.let { context.expressionTranspiler.resolveSourceSymbol(it) as? KtClassOrObject }
                if (current != null && declaresToString(current)) {
                    superClassDeclaresToString = true
                    break
                }
            }
        }
        if (!cls.isData() && !declaresToString(cls)) {
            if (!superClassDeclaresToString) {
                // Every regular class (root or child) emits its own toString() returning the fully
                // qualified Kotlin class name (approximating JVM's default ClassName@hash, without hash).
                // Use the original Kotlin class name (cls.name) for the FQN, not the transpiled name
                // which may differ due to @NativeName.
                val pkg = cls.containingKtFile.packageFqName.asString()
                val kotlinName = cls.name ?: name
                // The JVM's name, a nested class's with its outer class's (`pkg.Outer${'$'}Inner`), from core.
                val fqName =
                    cls.getUserData(com.isycat.ktox.core.KtoxLoweringPass.DEFAULT_TO_STRING)
                        ?: if (pkg.isNotEmpty()) "$pkg.$kotlinName" else kotlinName
                writer.beginBlock("function $name:toString()")
                writer.line("return \"$fqName\"")
                writer.endBlock()
            }
            // The BINDING is emitted either way, inherited body or not: lua looks `__tostring` up
            // with a RAW get on the instance's metatable, so a subclass that leaves it to the base
            // has no metamethod at all and prints its address.
            writer.line("$name.__tostring = function(a) return a:toString() end")
        }
        // The runtime class NAME, for `this::class.simpleName`: the read lowers to
        // `self.__ktox_class_name` through the instance's metatable chain, and only the engine-bound
        // class transpilers used to write the field — a plain class answered nil, so the same Kotlin
        // worked in one module and threw in the next. Last in the block: nothing pins what follows
        // the toString binding, and a method body reads it long after load.
        writer.line("$name.__ktox_class_name = \"$name\"")

        writer.line()
    }

    private fun emitOperatorMetamethods(
        cls: KtClass,
        className: String,
        context: TranspilerContext,
    ) {
        val writer = context.writer
        // Operator-ness is the descriptor's — the keyword on the declaration or on one it
        // overrides: an override of an interface's `operator fun invoke` need not repeat the
        // modifier, and keyed on the keyword alone it gets no `__call`. The keyword answers only
        // for a declaration the frontend did not analyze.
        val funcs =
            cls.body?.declarations?.filterIsInstance<KtNamedFunction>()?.filter { func ->
                (KtoxAnalysis.isOperator(func) ?: func.hasModifier(KtTokens.OPERATOR_KEYWORD)) ||
                    (
                        func.hasModifier(KtTokens.OVERRIDE_KEYWORD) &&
                            (
                                func.name == KotlinInfix.TO_STRING || func.name == KotlinInfix.EQUALS ||
                                    func.name == KotlinInfix.HASH_CODE
                            )
                    )
            } ?: return

        var hasGetOperator = false
        for (func in funcs) {
            val funcName = func.declaredNativeName() ?: func.name ?: continue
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
        // A ctor param carrying @NativeName is STORED under its native key (the constructor writes
        // `self.<native> = <param>`), so every synthesized member must READ that key too. Reading the
        // SOURCE name yields nil: copy() silently dropped the field, componentN() returned nil, and
        // equals() compared nil to nil so the field could never differ. Params/locals keep the
        // source name — only the `self.` field access is renamed.
        val fields = ctorParams.map { p -> resolveNativeName(p, p.name ?: "") ?: p.name ?: "_" }

        // equals()
        if (KotlinInfix.EQUALS !in definedMethods) {
            writer.beginBlock("function $name:equals(other)")
            // Kotlin's generated equals answers false for a value of another class - which a comparison reaching it
            // through an interface or Any hands it. A value from the wire carries no class, and is compared by its fields.
            writer.line("if type(other) ~= \"table\" then return false end")
            writer.line("local __mt = getmetatable(other)")
            writer.line("if __mt ~= nil and __mt ~= $name and not (type(__mt) == \"table\" and __mt.__index == $name) then return false end")
            if (fields.isEmpty()) {
                writer.line("return true")
            } else {
                // Kotlin's generated equals compares each field with `==`, i.e. with the FIELD's own
                // equality: a field holding another record, a list or a map is structural there too.
                // Only the non-nullable scalars are safe to hand to lua's `==` directly — which is
                // what core's [fieldComparesStructurally] decides, so both backends carve the same
                // line and a `List<Int>` field arriving from the wire as `{1 = 0}` still compares by
                // content rather than by table identity.
                val checks =
                    fields
                        .mapIndexed { index, field ->
                            if (ctorParams[index].fieldComparesStructurally()) {
                                "$name.__ktox_deep(${luaDot("self", field)}, ${luaDot("other", field)})"
                            } else {
                                "${luaDot("self", field)} == ${luaDot("other", field)}"
                            }
                        }.joinToString(" and ")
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
                val parts = fields.joinToString(" .. \", \" .. ") { "\"$it=\" .. ktox_tostring(${luaDot("self", it)})" }
                writer.line("return \"$name(\" .. $parts .. \")\"")
            }
            writer.endBlock()
            writer.line("$name.__tostring = function(a) return a:toString() end")
        }

        // copy()
        if (KotlinInfix.COPY !in definedMethods) {
            val params = ctorParams.joinToString(", ") { luaSafeLocalName(it.name ?: "_", it) }
            writer.beginBlock("function $name:copy($params)")
            for ((index, param) in ctorParams.withIndex()) {
                val pName = luaSafeLocalName(param.name ?: "_", param)
                writer.line("if $pName == nil then $pName = ${luaDot("self", fields[index])} end")
            }
            val args = ctorParams.joinToString(", ") { luaSafeLocalName(it.name ?: "_", it) }
            writer.line("return $name:new($args)")
            writer.endBlock()
        }

        // hashCode(): Kotlin's generated one - the first property's hash, then 31 * result + each next one's.
        if (KotlinInfix.HASH_CODE !in definedMethods) {
            writer.beginBlock("function $name:hashCode()")
            if (fields.isEmpty()) {
                writer.line("return 0")
            } else {
                writer.line("local h = ktox_hashCode(${luaDot("self", fields[0])})")
                for (field in fields.drop(1)) writer.line("h = ktox_wrap32(ktox_imul(h, 31) + ktox_hashCode(${luaDot("self", field)}))")
                writer.line("return h")
            }
            writer.endBlock()
        }

        // componentN()
        for ((index, param) in ctorParams.withIndex()) {
            val compName = "component${index + 1}"
            if (compName !in definedMethods) {
                writer.beginBlock("function $name:$compName()")
                writer.line("return ${luaDot("self", fields[index])}")
                writer.endBlock()
            }
        }
    }

    /**
     * Emits `<name>.__ktox_eq(a, b)` — the FREE structural comparer Kotlin's `==` lowers to for this
     * class.
     *
     * A free function keyed on the class, not a method and not the `__eq` metamethod, because the
     * values that matter never went through the constructor: pocket2's wire snapshots arrive as plain
     * tables with no metatable, so `a == b` on two of them is table identity and `a:equals(b)` is a
     * nil call. `__eq` is emitted as well and still serves hand-written lua and any constructed pair,
     * but it can never fire for a bare record — under 5.1 it is only consulted when BOTH operands
     * carry the same handler, and a bare table carries none.
     *
     * Deliberately EMITTED rather than shipped in ktox-lib, so the JS backend — which has no runtime
     * resource of its own — can render the identical semantics. One behaviour, two renderings.
     *
     * The order of the legs is the semantics:
     *  - identity first, which also settles two nils, two equal scalars and the same table twice;
     *  - a non-table pair answers the IEEE question Kotlin's `Double.equals` answers, not the one its
     *    `==` operator answers: NaN equals NaN here, because only a FIELD read reaches this;
     *  - a reachable `equals` WINS, so a hand-written override decides for any constructed value.
     *    The dot call passes `a` as the receiver, so it works on a bare table too;
     *  - failing that, THIS CLASS's own `equals` decides, called with `a` as the receiver. That is the
     *    leg the wire values need: a bare table reaches no method at all, so without it the declared
     *    equality of the very type the call site named was skipped in favour of a generic key walk —
     *    a walk that answers on keys the class never declared;
     *  - a table carrying a metatable with no `equals` is a class instance whose Kotlin equality IS
     *    identity — already answered above, so `false`. That is what keeps an engine handle from
     *    being deep-compared field by field and declared equal to a different handle;
     *  - only PLAIN tables — records, lists, maps as they arrive from the wire — are walked, keyed by
     *    key so `{1 = 0}` and any other own-key shape compare by content.
     */
    private fun emitStructuralComparer(
        name: String,
        context: TranspilerContext,
    ) {
        val writer = context.writer
        // The TYPED entry: the call site named this class, so this class's own equality is the answer
        // even when the value carries no metatable to reach it.
        writer.beginBlock("$name.__ktox_eq = function(a, b)")
        writer.line("if a == b then return true end")
        writer.line("if a == nil or b == nil then return false end")
        writer.line("if type(a) ~= \"table\" or type(b) ~= \"table\" then return a ~= a and b ~= b end")
        writer.line("if type(a.equals) == \"function\" then return a.equals(a, b) == true end")
        writer.line("if type($name.equals) == \"function\" then return $name.equals(a, b) == true end")
        writer.line("return $name.__ktox_deep(a, b)")
        writer.endBlock()
        // The UNTYPED walk, for values whose type nothing named: a FIELD, and this function's own
        // recursion. It must not reach for this class's equality — a list field is not an instance of
        // it, and comparing one through it reads fields that are nil on both sides and calls every
        // list equal.
        writer.beginBlock("$name.__ktox_deep = function(a, b)")
        writer.line("if a == b then return true end")
        writer.line("if a == nil or b == nil then return false end")
        writer.line("if type(a) ~= \"table\" or type(b) ~= \"table\" then return a ~= a and b ~= b end")
        writer.line("if type(a.equals) == \"function\" then return a.equals(a, b) == true end")
        writer.line("if getmetatable(a) ~= nil or getmetatable(b) ~= nil then return false end")
        writer.line("local count = 0")
        writer.beginBlock("for k, v in pairs(a) do")
        writer.line("count = count + 1")
        writer.line("if not $name.__ktox_deep(v, b[k]) then return false end")
        writer.endBlock()
        writer.line("for _ in pairs(b) do count = count - 1 end")
        writer.line("return count == 0")
        writer.endBlock()
    }

    /**
     * Emits an extern interface's default-bodied members as FREE functions.
     *
     * The receiver arrives as the first argument because it is the one thing a call site can count
     * on: an extern interface is a view over a handle the engine built, and `handle:getMoveId()`
     * finds a member only on handles whose class ktox emitted — nil, silently, on every other one.
     *
     * Each function still DISPATCHES to the handle's own member when it has one, so a class that
     * overrides the default keeps answering its override through the interface face; the body only
     * runs for the handles that carry nothing. WHICH members and WHAT name are core's
     * ([externInterfaceDefaultMembers], [externInterfaceDefaultFreeName]) — the call sites read the
     * same two, so the two halves cannot drift.
     */
    override fun transpileExternInterfaceDefaults(
        iface: KtClass,
        context: TranspilerContext,
    ) {
        val luaContext = context as? LuaFileTranspiler.LuaTranspilerContext ?: return
        val resolveClass = { simple: String ->
            context.expressionTranspiler.resolveSourceSymbol(simple) as? KtClassOrObject
        }
        val members = iface.externInterfaceDefaultMembers(resolveClass)
        if (members.isEmpty()) return
        val writer = context.writer
        val fileTranspiler = luaContext.fileTranspiler
        for (member in members) {
            val freeName = member.freeNameOn(iface)
            // The owner scope is the EXTERN interface, not the one that declared the member: `self`
            // here is a bare handle, so a member read inside the body owes the same free face this
            // function is. Scoping to the declaring interface emitted `self:getMoveId()` inside the
            // very function that exists because that call is nil.
            val ifaceExpr = fileTranspiler.makeExpression(iface)
            val ifaceContext = luaContext.makeInner(writer, ifaceExpr)
            val declared = member.function?.let { fileTranspiler.buildParamList(it) }.orEmpty()
            val params = if (declared.isEmpty()) "self" else "self, $declared"
            writer.beginBlock("function $freeName($params)")
            writer.line(
                "if self ~= nil and type(${luaDot("self", member.emittedName)}) == \"function\" then " +
                    "return self:${member.emittedName}($declared) end",
            )
            member.function?.let { fn ->
                val paramDefaults = fileTranspiler.buildParamDefaults(fn, ifaceContext)
                if (paramDefaults.isNotEmpty()) {
                    for (line in paramDefaults.lines()) writer.line(line)
                }
            }
            when (val body = member.body) {
                is KtBlockExpression -> ifaceExpr.transpileBlock(body, ifaceContext)
                else -> writer.line("return ${ifaceExpr.asExpression(body, ifaceContext)}")
            }
            writer.endBlock()
            writer.line()
        }
    }

    override fun transpileInterfaceDeclaration(
        iface: KtClass,
        name: String,
        context: TranspilerContext,
    ) {
        val writer = context.writer
        val emitAnnotations =
            (context as? LuaFileTranspiler.LuaTranspilerContext)?.fileTranspiler?.emitLuaLsAnnotations == true
        if (emitAnnotations) {
            writer.line("---@class $name")
        }
        writer.line("-- Interface: $name")
        // GLOBAL, like classes: an interface is a cross-file symbol, and a runtime `is` check
        // elsewhere (or in a function declared ABOVE this line) read a nil global against the
        // file-local table and answered false forever (#175).
        writer.line("$name = {}")
        writer.line("$name.__index = $name")
        // Identity key for ktox_isinstance: implementors record the interfaces they satisfy BY
        // NAME (a table reference would be nil under require cycles / declaration order).
        writer.line("$name.__ktox_class_name = \"$name\"")
        emitInterfaceMembership(iface, name, context)
        writer.line()

        iface.body?.let { body ->
            for (member in body.declarations) {
                when (member) {
                    // The stub's header goes through the keyword-safe spelling the class emission uses: a member
                    // named `then` or `end` cannot follow the colon (`function Greeter:then() end` is a syntax error
                    // the whole file dies of at load), and is declared as `Greeter["then"] = function(self) end`.
                    is KtNamedFunction -> {
                        // A DEFAULT body is a function on the interface's table, which `super<Greeter>.greet()` in
                        // an implementor reaches as `Greeter.greet(self)`; implementors that do not override take
                        // their copies as before. A bodiless member is a stub.
                        // An Any member's default (toString / equals / hashCode) never materializes anywhere, as before.
                        if (member.bodyExpression != null && member.name !in INTERFACE_ANY_MEMBERS) {
                            context.transpileDefault(member)
                            continue
                        }
                        val funcName = (member.name ?: continue) + member.memberOverloadSuffix()
                        val params = member.valueParameters.joinToString(", ") { it.name ?: "_" }
                        writer.line("${luaMethodHeader(name, ":", funcName, params)} end")
                    }

                    is KtProperty -> {
                        // A getter BODY is the interface's default, on its table as a default function is: `super.shade`
                        // in an implementor reaches it as `Colored.getShade(self)`.
                        if (member.getter?.bodyExpression != null) {
                            context.transpileDefault(member)
                            continue
                        }
                        // Default stub getter/setter
                        val getterName =
                            member.declaredNativeName("get") ?: member.declaredNativeName()
                                ?: "get${(member.name ?: "").replaceFirstChar { it.uppercaseChar() }}"
                        writer.line("${luaMethodHeader(name, ":", getterName, "")} end")
                    }

                    else -> {}
                }
            }
        }
        writer.line()
    }

    /** The Any members an interface may (invalidly) default: never emitted as a default anywhere. */
    private val INTERFACE_ANY_MEMBERS: Set<String> = setOf("toString", "equals", "hashCode")

    override fun transpileEnumClassDeclaration(
        enum: KtClass,
        name: String,
        context: TranspilerContext,
    ) {
        val writer = context.writer
        val emitAnnotations =
            (context as? LuaFileTranspiler.LuaTranspilerContext)?.fileTranspiler?.emitLuaLsAnnotations == true

        if (emitAnnotations) {
            // Build the list of entry values for the ---@alias annotation.
            // We resolve native names to produce accurate string literal types.
            val aliasValues =
                enum.body?.enumEntries?.mapNotNull { entry ->
                    val nativeName = entry.declaredNativeName() ?: entry.name ?: return@mapNotNull null
                    val firstArgExpression = enum.enumEntryValue(entry)
                    if (firstArgExpression != null) {
                        // Has a constructor arg — emit the expression as a literal type
                        context.expression(firstArgExpression)
                    } else {
                        // Default string value — emit as a quoted string literal type
                        "\"$nativeName\""
                    }
                } ?: emptyList()

            if (aliasValues.isNotEmpty()) {
                writer.line("---@alias $name ${aliasValues.joinToString(" | ")}")
            }
        }

        // The enum path deliberately skips transpileBodyDeclarations (entries are KtClass nodes
        // and would emit as broken classes), which also dropped every non-entry classifier nested
        // in an enum body. nestedClassifiers() is that exclusion, made explicit. Before the table,
        // because a companion constant emitted below runs at load and may construct one.
        enum.nestedClassifiers().forEach { context.transpileDefault(it) }

        // A GLOBAL, like classes/objects: the old `local` table made every cross-file
        // reference (which requires the file, then reads the global) silently nil
        // (KTOX-ISSUES #29).
        writer.line("$name = {}")
        writer.line()

        enum.body?.enumEntries?.forEach { entry ->
            val kotlinName = entry.name ?: return@forEach
            val nativeName = entry.declaredNativeName() ?: kotlinName

            // Enum entries may carry constructor arguments, e.g. `INVALID(0)`.
            // Navigate explicitly through KtInitializerList -> KtSuperTypeCallEntry
            // to avoid accidentally picking up a KtValueArgumentList belonging to
            // an annotation like @NativeName("...") on the same entry.
            val firstArgExpression = enum.enumEntryValue(entry)

            val value =
                if (firstArgExpression is KtExpression) {
                    context.expression(firstArgExpression)
                } else {
                    "\"$nativeName\""
                }

            writer.line("${luaDot(name, kotlinName)} = $value")
        }

        // `.ordinal` sidecar: entry values are their wire strings (identity at runtime),
        // so the declaration index lives in a value-keyed table — `x.ordinal` reads emit
        // `$name.__ktox_ordinal[x]` (LuaExpressionTranspiler routes on the receiver's
        // resolved enum type).
        val ordinalPairs =
            enum.body?.enumEntries?.mapIndexedNotNull { index, entry ->
                val kotlinName = entry.name ?: return@mapIndexedNotNull null
                "[$name.$kotlinName] = $index"
            } ?: emptyList()
        if (ordinalPairs.isNotEmpty()) {
            writer.line("$name.__ktox_ordinal = { ${ordinalPairs.joinToString(", ")} }")
            // `.name` sidecar: the KOTLIN entry name ("DIAMOND"), which is not the wire value and
            // not derivable from it. Same gap as ordinal, found from the JS side (#225) — a `.name`
            // read on an entry indexed the wire string here too and answered nil.
            val namePairs =
                enum.body?.enumEntries?.mapNotNull { entry ->
                    entry.name?.let { "[$name.$it] = \"$it\"" }
                } ?: emptyList()
            writer.line("$name.__ktox_name = { ${namePairs.joinToString(", ")} }")
        }
        // Ctor-property sidecars: `stat.wire` reads route through
        // `$name.__ktox_prop_wire[stat]` — the entry itself is a raw wire string at
        // runtime, so declared ctor vals live beside ordinal (#131: `it.wire` read nil
        // off the string and fromWire's find never matched).
        // An enum whose entries are CONSTRUCTED (core's ENUM_CONSTRUCTION) stores every property in a table its
        // constructors' functions fill, run for each entry below; the others' tables are written out.
        val construction = enum.getUserData(com.isycat.ktox.core.KtoxLoweringPass.ENUM_CONSTRUCTION)
        construction?.stored?.forEach { writer.line("$name.__ktox_prop_$it = {}") }
        enum.primaryConstructor?.valueParameters?.takeIf { construction == null }?.forEachIndexed { pIdx, param ->
            if (!param.hasValOrVar()) return@forEachIndexed
            val pName = param.name ?: return@forEachIndexed
            val pairs =
                enum.body?.enumEntries?.mapNotNull { entry ->
                    val entryName = entry.name ?: return@mapNotNull null
                    // The entry's argument or the parameter's DEFAULT — core owns that resolution,
                    // because an omitted argument still has a value and dropping it from the sidecar
                    // made every read of it nil (#249).
                    val arg = enumEntryArgument(entry, param, pIdx) ?: return@mapNotNull null
                    "[$name.$entryName] = ${context.expression(arg)}"
                } ?: emptyList()
            if (pairs.isNotEmpty()) {
                writer.line("$name.__ktox_prop_$pName = { ${pairs.joinToString(", ")} }")
            }
        }
        // `values()`: the entries in declaration order — `Enum.values()` call sites emit
        // verbatim, so the function must exist on the enum table (#130: BuffStat.values()
        // was a nil call in-game; the load harness never constructs stats).
        val entryRefs =
            enum.body?.enumEntries?.mapNotNull { entry -> entry.name?.let { "$name.$it" } } ?: emptyList()
        if (entryRefs.isNotEmpty()) {
            writer.line("function $name.values() return { ${entryRefs.joinToString(", ")} } end")
            // `valueOf(name)`: the entry of that Kotlin name, or Kotlin's IllegalArgumentException. It was never
            // defined - a nil call at the first use.
            val supers =
                com.isycat.ktox.core.KotlinMetadata.EXCEPTION_SUPERTYPES["IllegalArgumentException"].orEmpty().joinToString(", ") { "$it = true" }
            writer.line(
                "function $name.valueOf(name) for _, e in ipairs($name.values()) do if $name.__ktox_name[e] == name then return e end end " +
                    "error(ktox_exception(\"IllegalArgumentException\", \"No enum constant $name.\" .. name, {$supers})) end",
            )
        }

        // Each entry's construction, in the order they are declared: the function its constructor is, given the entry
        // and what the entry gives the constructor (the entry itself where that IS its value, which was evaluated once).
        construction?.entries?.forEach { entry ->
            val declared = enum.body?.enumEntries?.firstOrNull { it.name == entry.entry }
            val value = declared?.let { enum.enumEntryValue(it) }
            val arguments =
                entry.arguments
                    .map { argument ->
                        when {
                            argument == null -> "nil"
                            argument === value -> "$name.${entry.entry}"
                            else -> context.expression(argument)
                        }
                    }.dropLastWhile { it == "nil" }
            val function = entry.initializer.declaredExtensionFreeName() ?: "${name}_${entry.initializer.name}"
            writer.line("$function(${(listOf("$name.${entry.entry}") + arguments).joinToString(", ")})")
        }
        // What answers, for each entry, the members a SUPERTYPE reaches (core's ENUM_ENTRY_MEMBERS): an entry is a bare
        // value, so a call through the interface finds the enum's own function here. Each is named where it is called,
        // since the functions are declared after the enum.
        val entryMembers = enum.getUserData(com.isycat.ktox.core.KtoxLoweringPass.ENUM_ENTRY_MEMBERS).orEmpty()
        if (entryMembers.isNotEmpty() && entryRefs.isNotEmpty()) {
            val answers =
                entryMembers.flatMap { member ->
                    val answer =
                        member.constructorProperty?.let {
                            if (member.writes) {
                                "function(self, value) $name.__ktox_prop_$it[self] = value end"
                            } else {
                                "function(self) return $name.__ktox_prop_$it[self] end"
                            }
                        }
                            ?: (
                                member.getter
                                    ?: member.inherited?.freeName
                                    ?: member.function?.let { it.declaredExtensionFreeName() ?: "${name}_${it.name}" }
                            )?.let { "function(...) return $it(...) end" }
                            ?: return@flatMap emptyList()
                    member.names.map { "[\"$it\"] = $answer" }
                }
            writer.line("$name.__ktox_self = ktox_enum_selves($name.values(), { ${answers.joinToString(", ")} })")
            // A default the enum takes is the interface's own, run for the entry.
            for (default in entryMembers.mapNotNull { it.inherited }) {
                val parameters = if (default.isGetter) "self" else "self, ..."
                writer.line(
                    "function ${default.freeName}($parameters) return ${luaDot(default.interfaceName, default.member)}($parameters) end",
                )
            }
        }

        // Companion CONSTANTS, after `values()` because a static's initializer routinely reads
        // it (`val MAX = values().size`). Core decides which declarations these are and has
        // already rejected the ones no target can lower (#195).
        enum.enumCompanionProperties().forEach { prop ->
            val pName = prop.declaredNativeName() ?: prop.name ?: return@forEach
            writer.line("${luaDot(name, pName)} = ${context.expression(prop.initializer!!)}")
        }
        writer.line()

        // Companion members: statics on the enum table. The enum emitter previously stopped
        // at entries+sidecars, so `BuffStat.fromWire(...)` call sites referenced a function
        // that was never DEFINED (#131; the stats-flow sim caught it before a live run this
        // time). Deliberately NOT transpileBodyDeclarations: enum ENTRIES are KtClass nodes
        // in PSI and would emit as broken inner classes.
        enum.body
            ?.declarations
            ?.filterIsInstance<org.jetbrains.kotlin.psi.KtObjectDeclaration>()
            ?.firstOrNull { it.isCompanion() }
            ?.declarations
            ?.filterIsInstance<KtNamedFunction>()
            ?.forEach { fn ->
                // Emitted HERE, not via transpileDefault: the registry path rebuilds a
                // file-level context whose expression transpiler carries no owner class,
                // so the function transpiler dropped the member face entirely.
                val fnName = fn.declaredNativeName() ?: fn.name ?: return@forEach
                if (fn.valueParameters.any { it.hasDefaultValue() }) {
                    throw com.isycat.ktox.core.KtoxUnsupportedException(
                        "enum companion function '$fnName' has default parameter values — not yet wired (#131)",
                    )
                }
                val params = fn.valueParameters.mapNotNull { it.name }.joinToString(", ")
                when (val body = fn.bodyExpression) {
                    is org.jetbrains.kotlin.psi.KtBlockExpression -> {
                        writer.beginBlock("function $name.$fnName($params)")
                        (context.expressionTranspiler as LuaExpressionTranspiler).transpileBlock(body, context)
                        writer.endBlock()
                    }
                    null -> writer.line("function $name.$fnName($params) end")
                    else -> {
                        writer.beginBlock("function $name.$fnName($params)")
                        writer.line("return ${context.expression(body)}")
                        writer.endBlock()
                    }
                }
            }
    }

    override fun transpileConstructorCall(
        call: KtCallExpression,
        context: TranspilerContext,
    ): String {
        val callee = call.calleeExpression?.text ?: return ""
        val exprTranspiler = context.expressionTranspiler as LuaExpressionTranspiler
        val args = exprTranspiler.transpileArgs(call, context)
        return "$callee:new($args)"
    }

    override fun transpileConstructorParamInit(
        param: KtParameter,
        access: PropertyAccessInfo,
        paramName: String,
        context: TranspilerContext,
    ) {
        val writer = context.writer
        val rhs = luaSafeLocalName(paramName, param)
        if (access.isFunctionCall) {
            writer.line("self:${access.name}($rhs)")
        } else {
            writer.line("${luaDot("self", access.name)} = $rhs")
        }
    }
}
