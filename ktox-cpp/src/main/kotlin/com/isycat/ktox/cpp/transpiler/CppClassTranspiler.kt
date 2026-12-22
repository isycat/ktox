package com.isycat.ktox.cpp.transpiler

import com.isycat.ktox.core.KotlinMetadata
import com.isycat.ktox.core.KtClassTranspiler
import com.isycat.ktox.core.KtoxAnalysis
import com.isycat.ktox.core.KtoxLoweringPass
import com.isycat.ktox.cpp.transpiler.CppTypeModel.Companion.isReference
import com.isycat.ktox.core.PropertyAccessInfo
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.callsImplicitReceiverMemberFunction
import com.isycat.ktox.core.declaredExtensionFreeName
import com.isycat.ktox.core.declaredNativeName
import com.isycat.ktox.core.isLazyDelegate
import com.isycat.ktox.core.lazyDelegateBody
import com.isycat.ktox.core.memberEmission
import com.isycat.ktox.core.resolveNativeName
import com.isycat.ktox.core.usesBackingField
import org.jetbrains.kotlin.com.intellij.psi.PsiElement
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.psiUtil.containingClassOrObject
import org.jetbrains.kotlin.psi.KtAnonymousInitializer
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtCallElement
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtDeclaration
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtOperationReferenceExpression
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtSimpleNameExpression
import org.jetbrains.kotlin.psi.KtSuperTypeCallEntry
import org.jetbrains.kotlin.psi.KtSuperTypeEntry
import org.jetbrains.kotlin.psi.KtThisExpression

object CppClassTranspiler : KtClassTranspiler {
    /**
     * The init blocks and the property initializers of [cls] its constructor's BODY runs, in the order they stand.
     *
     * Kotlin runs the two in declaration order, each reading what stands above it. A default member initializer runs
     * before the whole body, with no constructor parameter in scope: an initializer that reads a parameter (core stamps
     * it) is the body's, and so is every one after the first declaration the body runs, or it would read what that one
     * has yet to write (`val doubled = by * 2; val shown = "$doubled"` showed 0). One that computes nothing - a
     * constant, a lambda - reads no state, and stays the field's own.
     */
    private fun runByTheConstructorBody(cls: KtClass): List<KtDeclaration> {
        val run = mutableListOf<KtDeclaration>()
        for (declaration in cls.body?.declarations.orEmpty()) {
            when (declaration) {
                is KtAnonymousInitializer -> run += declaration
                is KtProperty -> {
                    val initializer = declaration.initializer ?: continue
                    val readsParameter = declaration.getUserData(KtoxLoweringPass.INITIALIZER_READS_CONSTRUCTOR_PARAMETER) == true
                    if (readsParameter || (run.isNotEmpty() && computesWhereItStands(initializer))) run += declaration
                }
            }
        }
        return run
    }

    /** Whether [initializer] calls or reads anything as it is evaluated, a lambda's own body aside. */
    private fun computesWhereItStands(initializer: PsiElement): Boolean =
        initializer !is KtLambdaExpression &&
            (
                initializer is KtCallElement || initializer is KtSimpleNameExpression && initializer !is KtOperationReferenceExpression ||
                    initializer is KtThisExpression || initializer.children.any { computesWhereItStands(it) }
            )

    override fun transpileClassDeclaration(
        cls: KtClass,
        name: String,
        context: TranspilerContext,
    ) {
        val writer = context.writer as? CppWriter ?: return
        val ctx = context as? CppFileTranspiler.CppTranspilerContext ?: return
        val fileTranspiler = ctx.fileTranspiler
        val expr = context.expressionTranspiler as? CppExpressionTranspiler ?: return

        // A `value class` has NO emitted type, as in lua and JS: its construction and its underlying read erase to
        // identity, its members are free functions core moved out, and its name maps to the underlying type. A class
        // used to be emitted, whose `a + b` did not compile against the erased operands.
        if (cls.hasModifier(KtTokens.VALUE_KEYWORD) || cls.annotationEntries.any { it.shortName?.asString() == "JvmInline" }) {
            writer.line("// value class $name (erased to its underlying value)")
            writer.line()
            return
        }

        val isData = cls.hasModifier(KtTokens.DATA_KEYWORD)
        // An inner class (core's INNER_CLASS_OUTER) declares its bodied members here and defines them after the outer
        // they dereference (CppFileTranspiler.deferDefinition); a generic one, whose definitions would be templates,
        // stays inline.
        val savedOutOfLineOwner = fileTranspiler.outOfLineOwner
        val savedOutOfLineAfter = fileTranspiler.outOfLineAfter
        cls.getUserData(KtoxLoweringPass.INNER_CLASS_OUTER)?.takeIf { cls.typeParameters.isEmpty() }?.let { outer ->
            fileTranspiler.outOfLineOwner = name
            // After the OUTERMOST class the chain of inner classes reaches: an inner class of an inner class reads
            // through both outers, and each is defined after the class it holds, so its outer's outer was still
            // incomplete after its outer ("member access into incomplete type").
            fileTranspiler.outOfLineAfter =
                generateSequence(cls as org.jetbrains.kotlin.psi.KtClassOrObject) { it.containingClassOrObject }
                    .takeWhile { it.getUserData(KtoxLoweringPass.INNER_CLASS_OUTER) != null }
                    .last()
                    .getUserData(KtoxLoweringPass.INNER_CLASS_OUTER) ?: outer
        }
        val isOpen = cls.hasModifier(KtTokens.OPEN_KEYWORD)
        val isAbstract = cls.hasModifier(KtTokens.ABSTRACT_KEYWORD)
        val isSealed = cls.hasModifier(KtTokens.SEALED_KEYWORD)
        val isOpenLike = isOpen || isAbstract || isSealed

        val typeParams = cls.typeParameters
        if (typeParams.isNotEmpty()) {
            writer.line("template <${typeParams.joinToString(", ") { "typename ${it.name ?: "T"}" }}>")
        }

        val superClass =
            cls.superTypeListEntries
                .filterIsInstance<KtSuperTypeCallEntry>()
                .firstOrNull()
                ?.typeReference
                ?.text
                ?.substringBefore("(")

        // The arguments passed to the super class constructor (e.g. `Animal(name)` → "name").
        // The base's constructor arguments, rendered as expressions (a `*spread` is no C++), a trailing vararg packed
        // by the constructor core bound the call to (RESOLVED_CALLEE on the entry).
        val superCtorArgs =
            cls.superTypeListEntries
                .filterIsInstance<KtSuperTypeCallEntry>()
                .firstOrNull()
                ?.let { expr.buildCallElementArgList(it, context) }
                ?: ""

        // Additional interfaces (KtSuperTypeEntry, no constructor args) appear as
        // additional public bases in C++ multiple inheritance.
        // With their TYPE ARGUMENTS: `Names : Repo<String>` derives the template's instance.
        val extraBases =
            cls.superTypeListEntries
                .filterIsInstance<KtSuperTypeEntry>()
                .mapNotNull { it.typeReference?.text?.trim() }
                // `Comparable<T>` is no C++ class: a declared compareTo is what the free ordering operators read.
                .filterNot { it.substringBefore("<").trim() == "Comparable" }

        // Map the super-class name through the type mapper so that Kotlin exception types
        // (e.g. RuntimeException → std::runtime_error) resolve to their C++ equivalents.
        // Base-class lists take the POINTEE type — a base is a class, never a shared_ptr.
        val mappedSuperClass = superClass?.let { fileTranspiler.mapType(it, wrapPointer = false) }

        // A ROOT reference-model class (no superclass call entry) derives ktox::KtObject: the
        // enable_shared_from_this face `this`-as-value needs, and the virtual Any-shaped
        // toString a subclass override dispatches through. Non-root classes inherit it.
        val isPointerKind = fileTranspiler.typeModel.kindOf(cls) == CppClassKind.POINTER
        val rootObjectBase =
            "ktox::KtObject".takeIf { isPointerKind && superClass == null }
        // An interface is a VIRTUAL base: a class reaching one through two paths (it and an interface extending it) holds
        // it once, as Kotlin's type does.
        val allBases =
            listOfNotNull(mappedSuperClass ?: superClass).map { "public $it" } +
                extraBases.map { "public virtual ${fileTranspiler.mapType(it, wrapPointer = false)}" } +
                listOfNotNull(rootObjectBase).map { "public $it" }
        val classHeader =
            if (allBases.isNotEmpty()) {
                "class $name : ${allBases.joinToString(", ")}"
            } else {
                "class $name"
            }
        writer.beginBlock(classHeader)
        writer.dedent()
        writer.line("public:")
        writer.indent()
        // A member function named like one a base declares HIDES every base overload of that name in C++ (`S::f(string)`
        // hid `B::f(int)`, and `s.f(1)` did not compile); Kotlin's overload beside an inherited member keeps it. Each base
        // brings its own back in.
        for ((base, members) in hiddenBaseMembers(cls, listOfNotNull(mappedSuperClass ?: superClass) + extraBases, fileTranspiler)) {
            for (member in members) writer.line("using $base::$member;")
        }

        // Only val/var constructor parameters become member fields.
        // Plain constructor parameters (no val/var) are only used in the initializer list.
        // Params whose @set:NativeName setter is a function call don't get a backing field —
        // the native API handles storage; the constructor initializes via the setter call.
        val ctorParams = cls.primaryConstructorParameters
        val fieldParams = ctorParams.filter { it.hasValOrVar() }
        val plainFieldParams = fieldParams.filter { shouldEmitConstructorParamBackingField(it) }
        for (param in plainFieldParams) {
            val pName = resolveNativeName(param, param.name ?: "") ?: param.name ?: continue
            val pType = fileTranspiler.parameterType(param)
            writer.line("$pType $pName;")
        }
        // A constructor property that OVERRIDES an interface's answers the interface's virtual accessors too (an
        // interface-typed reference reads `getName()`; a class-typed one reads the field).
        for (param in plainFieldParams.filter { it.hasModifier(KtTokens.OVERRIDE_KEYWORD) }) {
            val pName = resolveNativeName(param, param.name ?: "") ?: param.name ?: continue
            val pType = fileTranspiler.parameterType(param)
            val capName = pName.replaceFirstChar { it.uppercaseChar() }
            writer.line("$pType get$capName() const { return $pName; }")
            if (param.isMutable) writer.line("void set$capName($pType value) { $pName = value; }")
        }

        // Member properties declared in the body
        // Emit backing fields only for properties that need them:
        // - Properties without explicit getter: normal backing field
        // - Properties with `by lazy`: hidden lazy backing field
        // - Properties with explicit getter using `field` keyword: hidden backing field
        // Properties with pure computed getters (no `field`) have no backing field.
        val body = cls.body
        val constructorRun = runByTheConstructorBody(cls)
        if (body != null) {
            for (decl in body.declarations) {
                if (decl is KtProperty) {
                    val pName = resolveNativeName(decl, decl.name ?: "") ?: decl.name ?: continue
                    // A property whose type Kotlin INFERS is a field all the same, and C++ allows `auto` for a
                    // variable but not for a non-static data member: `val items = mutableListOf<Int>()` emitted
                    // `auto items;` and failed the compile before anything read it. The frontend types every
                    // initializer, so the field takes the C++ type that type maps to — the same mapping a property
                    // that spells its type gets — and keeps `auto` only where analysis can name none.
                    val declaredType =
                        decl.typeReference?.text?.let { fileTranspiler.mapType(it) }
                            ?: decl.initializer?.let { KtoxAnalysis.expressionTypeText(it) }
                                ?.let { fileTranspiler.mapType(it) }
                            // A `by lazy` member's value type (core's LAZY_VALUE_TYPE): its slot is `std::optional<T>`.
                            ?: decl.getUserData(KtoxLoweringPass.LAZY_VALUE_TYPE)?.let { fileTranspiler.mapType(it) }
                            ?: "auto"
                    // A lateinit property (core's LATEINIT_PROPERTY) lives in an optional slot, so `::x.isInitialized`
                    // has something to ask and a read before the first assignment (core's LATEINIT_READ) can throw.
                    val pType = if (decl.getUserData(KtoxLoweringPass.LATEINIT_PROPERTY) == true) "std::optional<$declaredType>" else declaredType
                    val hasExplicitGetter = decl.getter?.bodyExpression != null
                    val isLazyDelegate = decl.isLazyDelegate()
                    // CORE settled which accessors actually touch the backing field. The regex over
                    // accessor SOURCE text this replaces read `get() = "field"` and `get() = field(3)`
                    // as backing-field users and allocated a slot for a property that has none.
                    val getterUsesField = hasExplicitGetter && decl.getter.usesBackingField()
                    val setterUsesField = decl.setter.usesBackingField()

                    when {
                        // An ABSTRACT property has no storage here: its accessor is pure virtual, the implementor's.
                        decl.hasModifier(KtTokens.ABSTRACT_KEYWORD) -> {}

                        isLazyDelegate -> {
                            writer.line("mutable std::optional<$pType> __${pName}_lazy;")
                        }

                        !hasExplicitGetter -> {
                            // The property's INITIALIZER is the field's, as a default member initializer: it runs
                            // before the constructor body, so an `init` block still reads the value. Without it the
                            // field was declared and never given one — `val name = "bag"` answered the empty string
                            // and `var total = 0` read an indeterminate int.
                            //
                            // Unless the constructor's BODY runs it, in its place among the init blocks
                            // ([runByTheConstructorBody]).
                            val initialValue =
                                decl.initializer
                                    ?.takeUnless { decl in constructorRun }
                                    ?.let { " = ${expr.asExpression(it, context)}" } ?: ""
                            writer.line("$pType $pName$initialValue;")
                        }

                        getterUsesField || setterUsesField -> {
                            // A bodied getter reads `field`: the storage is a hidden slot beside it, holding the
                            // property's initializer as a plain field would - without it `var y = "a"` read "" first.
                            val initialValue =
                                decl.initializer
                                    ?.takeUnless { decl in constructorRun }
                                    ?.let { " = ${expr.asExpression(it, context)}" } ?: ""
                            writer.line("$pType __${pName}_field$initialValue;")
                        }
                        // else: pure computed property, no backing field
                    }
                }
            }
        }

        // Constructor initializer list.
        // All ctor params appear in the C++ parameter list; only plain val/var ones appear in the
        // init list. Params with @set:NativeName function-call setters are initialized via body calls.
        // If there is a super-class, its constructor call is prepended to the init list.
        val hasNativeSetterParams = fieldParams.any { !shouldEmitConstructorParamBackingField(it) }
        val needsConstructor = ctorParams.isNotEmpty() || superCtorArgs.isNotEmpty() ||
            constructorRun.isNotEmpty() || hasNativeSetterParams
        if (needsConstructor) {
            val paramList =
                ctorParams.joinToString(", ") { param ->
                    val pName = param.name ?: "_"
                    "${fileTranspiler.parameterType(param)} $pName"
                }
            val fieldInitList =
                plainFieldParams.joinToString(", ") {
                    val pName = it.declaredNativeName() ?: it.name ?: "_"
                    "$pName(${it.name ?: "_"})"
                }
            val superInit =
                when {
                    // An exception base takes its message through its constructor: ktox::Throwable carries the
                    // message std::exception had none, so the `_what` field this used to emit instead is gone.
                    mappedSuperClass != null && superCtorArgs.isNotEmpty() -> "$mappedSuperClass($superCtorArgs)"

                    superClass != null && superCtorArgs.isNotEmpty() -> "$superClass($superCtorArgs)"

                    else -> ""
                }
            val initParts =
                listOfNotNull(superInit.takeIf { it.isNotEmpty() }, fieldInitList.takeIf { it.isNotEmpty() })
            val initList = initParts.joinToString(", ")
            writer.line()
            val needsBody = constructorRun.isNotEmpty() || hasNativeSetterParams
            if (needsBody) {
                val ctorHeader =
                    if (ctorParams.isNotEmpty()) {
                        if (initList.isNotEmpty()) "$name($paramList) : $initList" else "$name($paramList)"
                    } else {
                        "$name()"
                    }
                // An inner class's constructor body may dereference the outer (a property initializer reading it):
                // declared here, defined after the outer (core's INNER_CLASS_OUTER; CppFileTranspiler.deferDefinition).
                val deferredAfter = fileTranspiler.outOfLineAfter
                val bodyWriter = if (deferredAfter == null) writer else CppWriter()
                val bodyExpr = if (deferredAfter == null) expr else CppExpressionTranspiler(bodyWriter, cls, fileTranspiler)
                val bodyContext = if (deferredAfter == null) context else context.makeInner(bodyWriter, bodyExpr)
                if (deferredAfter != null) {
                    writer.line(if (ctorParams.isNotEmpty()) "$name($paramList);" else "$name();")
                    bodyWriter.beginBlock("inline $name::$ctorHeader")
                } else {
                    bodyWriter.beginBlock(ctorHeader)
                }
                transpileConstructorParamInits(cls, bodyContext)
                for (declaration in constructorRun) {
                    if (declaration is KtAnonymousInitializer) {
                        (declaration.body as? KtBlockExpression)?.let { bodyExpr.transpileBlock(it, bodyContext) }
                        continue
                    }
                    val property = declaration as? KtProperty ?: continue
                    val fieldName = property.declaredNativeName() ?: property.name ?: continue
                    val initializer = property.initializer ?: continue
                    // The storage: the hidden slot when a bodied getter reads `field`, else the plain field.
                    val hidden =
                        property.getter?.bodyExpression != null &&
                            (property.getter.usesBackingField() || property.setter.usesBackingField())
                    val storage = if (hidden) "__${fieldName}_field" else fieldName
                    bodyWriter.line("this->$storage = ${bodyExpr.asExpression(initializer, bodyContext)};")
                }
                bodyWriter.endBlock()
                if (deferredAfter != null) {
                    bodyWriter.line()
                    fileTranspiler.deferDefinition(deferredAfter, bodyWriter.toString())
                }
            } else {
                val ctorSig = if (initList.isNotEmpty()) "$name($paramList) : $initList" else "$name($paramList)"
                writer.line("$ctorSig {}")
            }
        }

        // data class auto-generated methods. Fields compare through ktox::eq — a field of
        // REFERENCE type must compare Kotlin's way (declared equals / structural for data,
        // identity otherwise), and raw shared_ptr == would silently be identity for all three.
        if (isData && ctorParams.isNotEmpty()) {
            writer.line()
            val equalsCond =
                ctorParams.joinToString(" && ") { p -> "ktox::eq(${p.name!!}, other.${p.name!!})" }
            writer.line("bool operator==(const $name& other) const { return $equalsCond; }")
            val toStringParts =
                ctorParams
                    .mapIndexed { i, p ->
                        val pName = p.name!!
                        // Printed under its KOTLIN name, whatever C++ spells the field (`default_`).
                        val label = p.getUserData(KtoxLoweringPass.ORIGINAL_NAME) ?: pName
                        if (i ==
                            0
                        ) {
                            "\"$name($label=\" + ktox::toString($pName)"
                        } else {
                            " + \", $label=\" + ktox::toString($pName)"
                        }
                    }.joinToString("") + " + \")\""
            // A data class may write its own toString, and one the LOWERING wrote (a native enum's name is not the
            // number a field holds) is one of those: two members of one name do not compile.
            val declaresToString =
                cls.body
                    ?.declarations
                    ?.filterIsInstance<org.jetbrains.kotlin.psi.KtNamedFunction>()
                    ?.any { it.name == "toString" } == true
            if (!declaresToString) writer.line("std::string toString() const { return $toStringParts; }")
            // Deriving the root - a reference class it extends, or a reference interface it implements (ktox::KtRoot) -
            // the data class overrides its virtual toString as well: through a base reference the root's own (a mangled
            // name and an address) answered.
            val derivesRoot =
                fileTranspiler.typeModel.kindOf(cls) == CppClassKind.POINTER ||
                    cls.superTypeListEntries.any {
                        (it is KtSuperTypeCallEntry || it is KtSuperTypeEntry) &&
                            fileTranspiler.typeModel.isPointer(it.typeReference?.text?.substringBefore('<')?.trim())
                    }
            if (!declaresToString && derivesRoot) {
                writer.line("std::string toString() override { return static_cast<const $name*>(this)->toString(); }")
            }
            // copy() answers a FRESH reference over a field-wise copy — mutating the copy must
            // not touch the original, exactly Kotlin's copy(). Every property is an optional parameter, in
            // declaration order: a call names the ones it changes and the rest keep the original's values
            // (see CppExpressionTranspiler's copy call rendering).
            val copyParams =
                ctorParams.joinToString(", ") { p ->
                    val pType = p.typeReference?.text?.let { fileTranspiler.mapType(it) } ?: "auto"
                    "std::optional<$pType> ${p.name!!} = std::nullopt"
                }
            writer.beginBlock("std::shared_ptr<$name> copy($copyParams) const")
            writer.line("auto __copy = std::make_shared<$name>(*this);")
            ctorParams.forEach { p -> writer.line("if (${p.name!!}) __copy->${p.name!!} = *${p.name!!};") }
            writer.line("return __copy;")
            writer.endBlock()
            ctorParams.forEachIndexed { i, p ->
                writer.line("auto component${i + 1}() const { return ${p.name!!}; }")
            }
            // hashCode(): Kotlin's generated one - the first property's hash, then 31 * result + each next one's, in
            // 32-bit unsigned arithmetic so the wrap is defined.
            val declaresHashCode =
                cls.body
                    ?.declarations
                    ?.filterIsInstance<org.jetbrains.kotlin.psi.KtNamedFunction>()
                    ?.any { it.name == "hashCode" } == true
            // Only a class deriving the root (the POINTER kind) overrides its virtuals. A data class is held by reference
            // without the root: its operator== is what ktox::eq and an Any's equality read, and its hashCode a plain member
            // both find.
            // A data class that EXTENDS a reference class (a sealed class's subclass) derives the root through it, and
            // ktox::eq reaches the root's identity equals first: it overrides the virtuals too. So does one IMPLEMENTING
            // a reference interface, which derives ktox::KtRoot: an interface-typed `==`, a hash and a string of it reach
            // the virtuals, where they compared and hashed identities.
            val reference = derivesRoot
            if (!declaresHashCode) {
                writer.beginBlock(if (reference) "int32_t hashCode() override" else "int32_t hashCode() const")
                // `__h`, not `h`: a field of that name (a Rect's height) shadowed the local, and the hash read the local.
                writer.line("uint32_t __h = static_cast<uint32_t>(ktox::hashCode(${ctorParams[0].name!!}));")
                for (p in ctorParams.drop(1)) writer.line("__h = __h * 31u + static_cast<uint32_t>(ktox::hashCode(${p.name!!}));")
                writer.line("return static_cast<int32_t>(__h);")
                writer.endBlock()
            }
            // equals(Any?): the structural comparison above, through the root's virtual, so a data class compared as
            // an Any (a key, a set member, an `Any?` parameter) compares Kotlin's way.
            val declaresEquals =
                cls.body
                    ?.declarations
                    ?.filterIsInstance<org.jetbrains.kotlin.psi.KtNamedFunction>()
                    ?.any { it.name == "equals" } == true
            if (!declaresEquals && reference) {
                writer.line("bool equals(std::optional<ktox::Any> other) override { auto o = ktox::anyAsOrNull<$name>(other); return o.has_value() && *this == **o; }")
            }
        }

        writer.line()

        // Member functions, property accessors, and companion object members
        if (body != null) {
            // While this class's accessor bodies are emitted, `field` names the storage this class declared
            // (see CppFileTranspiler.plainStoredProperties); a plain getter's property is stored plainly.
            val outerPlainStored = fileTranspiler.plainStoredProperties
            fileTranspiler.plainStoredProperties =
                body.declarations
                    .filterIsInstance<KtProperty>()
                    .filter { it.getter?.bodyExpression == null && !it.isLazyDelegate() }
                    .mapNotNull { it.name }
                    .toSet()
            for (decl in body.declarations) {
                when (decl) {
                    is KtNamedFunction -> {
                        context.transpileDefault(decl)
                    }

                    // Companion object: expand its members as static class members. A NESTED object or class is
                    // hoisted to the top level by the file (each before or after its owner), not emitted again here:
                    // `class Empty : public Shape` inside Shape derived from an incomplete type.
                    is org.jetbrains.kotlin.psi.KtObjectDeclaration -> {
                        if (decl.isCompanion() && cls.typeParameters.isEmpty()) {
                            context.transpileDefault(decl)
                        } else if (decl.isCompanion()) {
                            // A GENERIC class's companion: a template's static is reachable only with its arguments
                            // (`Box::of` named nothing) and the companion's own `T` shadowed the class's, so its members
                            // live in a struct of their own after the class. The expansion writes through the file's
                            // writer (a fresh context), so what it wrote here is cut out and moved.
                            val mark = writer.mark()
                            context.transpileDefault(decl)
                            val members = writer.takeFrom(mark)
                            fileTranspiler.deferDefinition(name, "struct ${name}_Companion {\n$members};\n\n")
                        }
                    }

                    is KtClass -> {}

                    is KtProperty -> {
                        val pName = decl.name ?: continue
                        val pType = decl.typeReference?.text?.let { fileTranspiler.mapType(it) } ?: "auto"
                        val getter = decl.getter
                        val isLazyDelegate = decl.isLazyDelegate()
                        // An accessor annotated @get:/@set:NativeName is DEFINED under that name - it is what every
                        // use site calls (core resolves the reads and writes to it) and what hand-written C++ calls:
                        // over the backing field when the accessor has no body of its own. An abstract property's
                        // accessor is an implementor's and is not defined here.
                        val fieldName = resolveNativeName(decl, pName) ?: pName
                        val getterName = decl.declaredNativeName("get") ?: "get${pName.replaceFirstChar { it.uppercaseChar() }}"
                        val setterName = decl.declaredNativeName("set") ?: "set${pName.replaceFirstChar { it.uppercaseChar() }}"
                        val hasBackingField =
                            getter?.bodyExpression == null && !isLazyDelegate && !decl.hasModifier(KtTokens.ABSTRACT_KEYWORD)
                        // Explicit getter → emit as a member function
                        if (getter?.bodyExpression != null) {
                            val body2 = getter.bodyExpression!!
                            // A getter that hands `this` on as a VALUE (a delegated property's `getValue(this, "x")`)
                            // needs the non-const shared_from_this, and one that calls a member function of its own
                            // class (`get() = field(3)`) calls a non-const member; every other bodied getter is const.
                            val handsThisOn =
                                org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
                                    .findChildrenOfType(body2, org.jetbrains.kotlin.psi.KtThisExpression::class.java)
                                    .any { it.parent is org.jetbrains.kotlin.psi.KtValueArgument } ||
                                    body2.callsImplicitReceiverMemberFunction()
                            // An OPEN property's getter is virtual, as an open function is: an override's is the one a
                            // base-typed reference reaches.
                            // A getter that WRITES - a read counter, a cache - is no const member: `reads += 1` bound a
                            // const field to the runtime's reference parameter.
                            val writes =
                                org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
                                    .collectElementsOfType(body2, org.jetbrains.kotlin.psi.KtBinaryExpression::class.java)
                                    .any { it.operationToken in KtTokens.ALL_ASSIGNMENTS } ||
                                    org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
                                        .collectElementsOfType(body2, org.jetbrains.kotlin.psi.KtUnaryExpression::class.java)
                                        .any { it.operationToken == KtTokens.PLUSPLUS || it.operationToken == KtTokens.MINUSMINUS }
                            val getterSignature = "$pType $getterName()${if (handsThisOn || writes) "" else " const"}"
                            val getterDeclaredAs = if (decl.hasModifier(KtTokens.OPEN_KEYWORD)) "virtual $getterSignature" else getterSignature
                            bodiedMember(context, cls, getterSignature, declaredAs = getterDeclaredAs) { ex, cx, w ->
                                if (body2 is org.jetbrains.kotlin.psi.KtBlockExpression) {
                                    ex.transpileBlock(body2, cx)
                                } else {
                                    w.line("return ${ex.asExpression(body2, cx)};")
                                }
                            }
                        } else if ((decl.declaredNativeName("get") != null || decl.hasModifier(KtTokens.OVERRIDE_KEYWORD)) && hasBackingField) {
                            // Annotated, or overriding an interface's property: the accessor the interface declares.
                            writer.beginBlock("$pType $getterName() const")
                            writer.line("return $fieldName;")
                            writer.endBlock()
                            writer.line()
                        } else if (decl.hasModifier(KtTokens.ABSTRACT_KEYWORD)) {
                            // An ABSTRACT property: pure virtual accessors, which every read goes through (core's rule).
                            writer.line("virtual $pType $getterName() const = 0;")
                            if (decl.isVar) writer.line("virtual void $setterName($pType value) = 0;")
                            writer.line()
                        }
                        // `by lazy` delegate → emit cached getter. The memo is EMPLACED, never
                        // assigned — see [CppExpressionTranspiler.lazyMemoValue] for both halves
                        // of why.
                        if (isLazyDelegate) {
                            val lazyBody = decl.lazyDelegateBody() as? KtBlockExpression
                            // Not const: the initializer runs the first time, and may assign the object's members (a
                            // `loads += 1` inside the lazy block did not compile against a const `this`).
                            writer.beginBlock(
                                "$pType get${pName.replaceFirstChar { it.uppercaseChar() }}()",
                            )
                            writer.beginBlock("if (!__${pName}_lazy.has_value())")
                            if (lazyBody != null) {
                                writer.line("__${pName}_lazy.emplace(${expr.lazyMemoValue(lazyBody, context, pType)});")
                            }
                            writer.endBlock()
                            writer.line("return *__${pName}_lazy;")
                            writer.endBlock()
                            writer.line()
                        }
                        // Explicit setter (var)
                        val setter = decl.setter
                        if (decl.isVar && setter?.bodyExpression != null) {
                            val setterBody = setter.bodyExpression!!
                            val paramName = setter.parameter?.name ?: "value"
                            bodiedMember(context, cls, "void $setterName($pType $paramName)") { ex, cx, w ->
                                if (setterBody is org.jetbrains.kotlin.psi.KtBlockExpression) {
                                    ex.transpileBlock(setterBody, cx)
                                } else {
                                    w.line("${ex.asExpression(setterBody, cx)};")
                                }
                            }
                        } else if (decl.isVar && (decl.declaredNativeName("set") != null || decl.hasModifier(KtTokens.OVERRIDE_KEYWORD)) && hasBackingField) {
                            writer.beginBlock("void $setterName($pType value)")
                            writer.line("$fieldName = value;")
                            writer.endBlock()
                            writer.line()
                        }
                    }
                }
            }
            fileTranspiler.plainStoredProperties = outerPlainStored
        }

        // Interface DEFAULT members the class does not provide (core's OWED_INTERFACE_DEFAULTS), materialized here
        // as lua and JS do: a C++ class with a pure virtual left undefined is abstract, so `Loud : Greeter` (greet()
        // left to the default) could not be constructed at all. The body renders with THIS class as its owner - its
        // members are what the default reads (the field an override property is, the accessor a bodied one is).
        val defaults = cls.getUserData(KtoxLoweringPass.OWED_INTERFACE_DEFAULTS).orEmpty()
        if (defaults.isNotEmpty()) {
            val memberCtx = fileTranspiler.createTargetContext(cls)
            val memberExpr = memberCtx.expressionTranspiler as CppExpressionTranspiler
            for (member in defaults) {
                val fn = member.function
                val returnType =
                    if (fn != null) {
                        fileTranspiler.resolvedReturnType(fn)
                    } else {
                        (member.declaration as? KtProperty)?.typeReference?.text?.let { fileTranspiler.mapType(it) } ?: "auto"
                    }
                val header =
                    if (fn != null) {
                        "virtual $returnType ${member.emittedName}(${fileTranspiler.buildParamList(fn)})"
                    } else {
                        "virtual $returnType ${member.emittedName}() const"
                    }
                writer.beginBlock(header)
                when (val body = member.body) {
                    is org.jetbrains.kotlin.psi.KtBlockExpression -> memberExpr.transpileBlock(body, memberCtx)
                    else -> {
                        val rendered = memberExpr.asExpression(body, memberCtx)
                        writer.line(if (returnType == "void") "$rendered;" else "return $rendered;")
                    }
                }
                writer.endBlock()
                writer.line()
            }
        }

        // A class no toString in its hierarchy overrides prints the JVM name it prints before its identity hash (core's
        // DEFAULT_TO_STRING), where the root's answered the mangled C++ type name. Only a class deriving the root has the
        // virtual.
        if (fileTranspiler.typeModel.kindOf(cls) == CppClassKind.POINTER) {
            cls.getUserData(KtoxLoweringPass.DEFAULT_TO_STRING)?.let {
                writer.line("std::string toString() override { return \"$it\"; }")
                writer.line()
            }
        }

        // Virtual destructor for open/abstract/sealed classes
        if (isOpenLike) {
            writer.line("virtual ~$name() = default;")
            writer.line()
        }

        writer.endBlock(";")

        // Emit free operator overloads for `operator fun` methods
        if (body != null) {
            emitOperatorOverloads(name, cls, fileTranspiler, expr, writer, context)
        }

        writer.line()
        fileTranspiler.outOfLineOwner = savedOutOfLineOwner
        fileTranspiler.outOfLineAfter = savedOutOfLineAfter
    }

    /**
     * Maps Kotlin operator method names to the corresponding C++ operator symbol.
     */
    private val BINARY_OPERATOR_MAP: Map<String, String> =
        mapOf(
            "plus" to "+",
            "minus" to "-",
            "times" to "*",
            "div" to "/",
            "rem" to "%",
            "plusAssign" to "+=",
            "minusAssign" to "-=",
            "timesAssign" to "*=",
            "divAssign" to "/=",
            "remAssign" to "%=",
        )

    private val UNARY_OPERATOR_MAP: Map<String, String> =
        mapOf(
            "unaryMinus" to "-",
            "unaryPlus" to "+",
            "not" to "!",
            "inc" to "++",
            "dec" to "--",
        )

    /**
     * The member functions [cls] declares under a name a base also declares one under, with a signature [cls] does not
     * declare, by the base as C++ spells it ([bases], the Kotlin supertypes): the base overloads C++ would hide behind
     * [cls]'s own. Only bases the program declares, whose members it can list; a member's name is the one it emits under.
     */
    private fun hiddenBaseMembers(
        cls: KtClass,
        bases: List<String>,
        fileTranspiler: CppFileTranspiler,
    ): Map<String, List<String>> {
        fun emitted(fn: KtNamedFunction): String? = fn.memberEmission()?.name ?: fn.name
        fun signature(fn: KtNamedFunction): String = fn.valueParameters.joinToString(",") { it.typeReference?.text.orEmpty() }
        // Each name [cls] declares, with the signatures it declares under it.
        val own = HashMap<String, MutableSet<String>>()
        for (fn in cls.body?.functions.orEmpty()) emitted(fn)?.let { own.getOrPut(it) { HashSet() }.add(signature(fn)) }
        if (own.isEmpty()) return emptyMap()
        // Each name a base declares (or one of its own bases), with its signatures.
        fun membersOf(
            declaration: org.jetbrains.kotlin.psi.KtClassOrObject,
            into: MutableMap<String, MutableSet<String>>,
            seen: MutableSet<org.jetbrains.kotlin.psi.KtClassOrObject>,
        ) {
            if (!seen.add(declaration)) return
            for (fn in declaration.body?.functions.orEmpty()) emitted(fn)?.let { into.getOrPut(it) { HashSet() }.add(signature(fn)) }
            for (entry in declaration.superTypeListEntries) {
                val simple = entry.typeReference?.text?.substringBefore('<')?.substringBefore('(')?.trim()?.substringAfterLast('.') ?: continue
                val parent = fileTranspiler.resolveSymbols(simple).filterIsInstance<org.jetbrains.kotlin.psi.KtClassOrObject>().firstOrNull() ?: continue
                membersOf(parent, into, seen)
            }
        }
        val hidden = LinkedHashMap<String, List<String>>()
        for (base in bases) {
            val simple = base.substringBefore('<').trim().substringAfterLast('.').substringAfterLast(':')
            val declaration = fileTranspiler.resolveSymbols(simple).filterIsInstance<org.jetbrains.kotlin.psi.KtClassOrObject>().firstOrNull() ?: continue
            val inherited = HashMap<String, MutableSet<String>>()
            membersOf(declaration, inherited, HashSet())
            // A name whose base signatures [cls] does not all redeclare: the rest would be hidden.
            val shared = own.keys.filter { name -> inherited[name]?.any { it !in own.getValue(name) } == true }.sorted()
            if (shared.isNotEmpty()) hidden[fileTranspiler.mapType(base, wrapPointer = false)] = shared
        }
        return hidden
    }

    /**
     * Emits a member with a body: in the class, or - for an inner class, whose members dereference an outer that is
     * complete only after it (fileTranspiler.outOfLineAfter) - declared in the class and defined after the outer.
     */
    private fun bodiedMember(
        context: TranspilerContext,
        cls: KtClass,
        signature: String,
        /** What the in-class DECLARATION carries and the out-of-line definition may not: `virtual `, a default argument. */
        declaredAs: String = signature,
        body: (CppExpressionTranspiler, TranspilerContext, CppWriter) -> Unit,
    ) {
        val writer = context.writer as CppWriter
        val expr = context.expressionTranspiler as CppExpressionTranspiler
        val fileTranspiler = (context as CppFileTranspiler.CppTranspilerContext).fileTranspiler
        val after = fileTranspiler.outOfLineAfter
        val owner = fileTranspiler.outOfLineOwner
        if (after == null || owner == null) {
            writer.beginBlock(declaredAs)
            body(expr, context, writer)
            writer.endBlock()
            writer.line()
            return
        }
        writer.line("$declaredAs;")
        writer.line()
        val out = CppWriter()
        val outExpr = CppExpressionTranspiler(out, cls, fileTranspiler)
        val outContext = context.makeInner(out, outExpr)
        // `R name() const` -> `inline R Owner::name() const`
        val open = signature.indexOf('(')
        val nameStart = signature.lastIndexOf(' ', open) + 1
        out.beginBlock("inline " + signature.substring(0, nameStart) + "$owner::" + signature.substring(nameStart))
        body(outExpr, outContext, out)
        out.endBlock()
        out.line()
        fileTranspiler.deferDefinition(after, out.toString())
    }

    private fun emitOperatorOverloads(
        className: String,
        cls: KtClass,
        fileTranspiler: CppFileTranspiler,
        expr: CppExpressionTranspiler,
        writer: CppWriter,
        context: TranspilerContext,
    ) {
        val body = cls.body ?: return
        // Reference-model classes (POINTER and DATA alike): operands at every call site are
        // std::shared_ptr, so the free overloads forward through the reference and dereference
        // the member. equals/compareTo emit NOTHING here — ktox::eq/ktox::lt (the ==/<
        // lowerings) call the members directly, and a free ==/< on shared_ptr operands would
        // silently shadow reference identity.
        val isPointerKind = fileTranspiler.typeModel.kindOf(cls).isReference
        for (decl in body.declarations) {
            if (decl !is KtNamedFunction) continue
            if (!decl.hasModifier(KtTokens.OPERATOR_KEYWORD) &&
                !decl.hasModifier(KtTokens.OVERRIDE_KEYWORD)
            ) {
                continue
            }
            val funcName = decl.name ?: continue
            // The operator is the Kotlin name's (`not`), the call the emitted one (`not_`, respelled for C++'s word).
            val kotlinName = decl.getUserData(KtoxLoweringPass.ORIGINAL_NAME) ?: funcName
            val params = decl.valueParameters
            val returnType = fileTranspiler.buildReturnType(decl)

            if (isPointerKind) {
                val ref = "const std::shared_ptr<$className>&"
                when {
                    UNARY_OPERATOR_MAP.containsKey(kotlinName) -> {
                        val op = UNARY_OPERATOR_MAP[kotlinName]!!
                        writer.line("inline $returnType operator$op($ref a) { return a->$funcName(); }")
                    }

                    BINARY_OPERATOR_MAP.containsKey(kotlinName) -> {
                        val op = BINARY_OPERATOR_MAP[kotlinName]!!
                        val rhsType =
                            params
                                .firstOrNull()
                                ?.typeReference
                                ?.text
                                ?.let { fileTranspiler.mapType(it) }
                                ?: "auto"
                        if (funcName.endsWith("Assign")) {
                            // Kotlin's opAssign mutates THROUGH the reference; the pointer itself
                            // never reseats, so a `val` receiver (const shared_ptr) stays legal.
                            writer.line(
                                "inline void operator$op($ref a, $rhsType b) { a->$funcName(b); }",
                            )
                        } else {
                            writer.line(
                                "inline $returnType operator$op($ref a, $rhsType b) { return a->$funcName(b); }",
                            )
                        }
                    }
                    // equals/compareTo: routed through ktox::eq / ktox::lt-family at ==/< sites.
                    // get/set/invoke: rendered at call sites through the reference (a->get(k)).
                }
                continue
            }

            when {
                UNARY_OPERATOR_MAP.containsKey(kotlinName) -> {
                    val op = UNARY_OPERATOR_MAP[kotlinName]!!
                    writer.line("inline $returnType operator$op($className a) { return a.$funcName(); }")
                }

                funcName == "equals" -> {
                    writer.line("inline bool operator==($className a, $className b) { return a.equals(b); }")
                    writer.line("inline bool operator!=($className a, $className b) { return !a.equals(b); }")
                }

                funcName == "compareTo" -> {
                    writer.line(
                        "inline bool operator<($className a, $className b) { return a.compareTo(b) < 0; }",
                    )
                    writer.line(
                        "inline bool operator<=($className a, $className b) { return a.compareTo(b) <= 0; }",
                    )
                    writer.line(
                        "inline bool operator>($className a, $className b) { return a.compareTo(b) > 0; }",
                    )
                    writer.line(
                        "inline bool operator>=($className a, $className b) { return a.compareTo(b) >= 0; }",
                    )
                }

                funcName == "get" -> {
                    val idxType =
                        params
                            .firstOrNull()
                            ?.typeReference
                            ?.text
                            ?.let { fileTranspiler.mapType(it) }
                            ?: "auto"
                    writer.line(
                        "inline $returnType operator[]($className& a, $idxType k) { return a.get(k); }",
                    )
                }

                funcName == "set" -> {
                    // C++ subscript operator can only take exactly one argument in addition to the
                    // implicit object parameter.  A two-argument set(k, v) cannot be represented as
                    // operator[]  — skip the overload and leave the named method callable as a.set(k, v).
                }

                funcName == "invoke" -> {
                    // operator() is emitted as a member function by CppFunctionTranspiler
                    // (renaming `invoke` → `operator()`).  A free-function overload is not
                    // valid in C++ for operator() — no additional emission needed here.
                }

                BINARY_OPERATOR_MAP.containsKey(kotlinName) -> {
                    val op = BINARY_OPERATOR_MAP[kotlinName]!!
                    val rhsType =
                        params
                            .firstOrNull()
                            ?.typeReference
                            ?.text
                            ?.let { fileTranspiler.mapType(it) }
                            ?: "auto"
                    if (funcName.endsWith("Assign")) {
                        writer.line(
                            "inline $className& operator$op($className& a, $rhsType b) { a.$funcName(b); return a; }",
                        )
                    } else {
                        writer.line(
                            "inline $returnType operator$op($className a, $rhsType b) { return a.$funcName(b); }",
                        )
                    }
                }
            }
        }
    }

    /** The Any members an interface may (invalidly) default: never emitted as a default anywhere. */
    private val INTERFACE_ANY_MEMBERS: Set<String> = setOf("toString", "equals", "hashCode")

    /** The file's own pass declares every classifier of the file, a nested one included (CppFileTranspiler). */
    override fun transpileClassifiersDeclaredIn(
        owner: KtClass,
        context: TranspilerContext,
    ) = Unit

    /** An interface's companion is emitted inside the interface ([transpileInterfaceDeclaration]), not after it. */
    override fun transpileInterfaceCompanion(
        iface: KtClass,
        companion: org.jetbrains.kotlin.psi.KtObjectDeclaration,
        context: TranspilerContext,
    ) = Unit

    override fun transpileInterfaceDeclaration(
        iface: KtClass,
        name: String,
        context: TranspilerContext,
    ) {
        val writer = context.writer as? CppWriter ?: return
        val ctx = context as? CppFileTranspiler.CppTranspilerContext ?: return
        val functions = iface.body?.declarations.orEmpty().filterIsInstance<KtNamedFunction>()
        val properties = iface.body?.declarations.orEmpty().filterIsInstance<KtProperty>()
        // A PURE-DATA interface is an AGGREGATE struct: its properties as fields and no virtual
        // destructor. The object literal — the only construction an interface has — lowers to a
        // designated initialiser, which is only legal on an aggregate; the old emission (empty
        // class, unconditional virtual dtor) made every such literal a compile error three files
        // from its cause, and the properties were not members at all.
        // A GENERIC interface is a template.
        val template = ctx.fileTranspiler.buildTemplateParams(iface.typeParameters)
        // An AGGREGATE unless the type model says otherwise: a named class implementing it, or a property with a getter
        // body, makes it a class of virtual accessors (CppTypeModel).
        if (functions.isEmpty() && ctx.fileTranspiler.typeModel.kindOf(iface) != CppClassKind.POINTER) {
            template?.let { writer.line(it) }
            writer.beginBlock("struct $name")
            for (prop in properties) {
                // Kotlin requires a type on an interface property, so the reference is always there.
                val fieldType = prop.typeReference?.text?.let { ctx.fileTranspiler.mapType(it) } ?: "auto"
                writer.line("$fieldType ${prop.declaredNativeName() ?: prop.name};")
            }
            writer.endBlock(";")
            writer.line()
            return
        }
        // A GENERIC interface derives a non-template STAR base holding its members that name no type parameter: what
        // `Repo<*>` is here (`is Repo<*>` asked for a `Repo<Any?>`, which no implementor is).
        val typeParameterNames = iface.typeParameters.mapNotNull { it.name }
        fun namesTypeParameter(text: String): Boolean = typeParameterNames.any { Regex("\\b${Regex.escape(it)}\\b").containsMatchIn(text) }
        val starBase = if (typeParameterNames.isNotEmpty()) "${name}_Star" else null
        if (starBase != null) {
            writer.beginBlock("class $starBase")
            writer.dedent()
            writer.line("public:")
            writer.indent()
            for (decl in functions) {
                if (decl.typeParameters.isNotEmpty() || decl.name in INTERFACE_ANY_MEMBERS) continue
                val returnType = ctx.fileTranspiler.resolvedReturnType(decl)
                val params = ctx.fileTranspiler.buildParamList(decl)
                if (namesTypeParameter(returnType) || namesTypeParameter(params)) continue
                writer.line("virtual $returnType ${decl.memberEmission()?.name ?: decl.declaredNativeName() ?: decl.name ?: "unknown"}($params) = 0;")
            }
            for (prop in properties) {
                val propType = prop.typeReference?.text?.let { ctx.fileTranspiler.mapType(it) } ?: continue
                if (namesTypeParameter(propType)) continue
                val propName = prop.declaredNativeName() ?: prop.name ?: continue
                writer.line("virtual $propType get${propName.replaceFirstChar { it.uppercaseChar() }}() const = 0;")
            }
            writer.line("virtual ~$starBase() = default;")
            writer.endBlock(";")
            writer.line()
        }
        // The interfaces it extends are its (virtual) bases: an `Entity : Named` implementor is a Named.
        val superInterfaces =
            iface.superTypeListEntries
                .mapNotNull { it.typeReference?.text?.trim() }
                .filter { ctx.fileTranspiler.typeModel.kindOf(it.substringBefore('<').trim()) == CppClassKind.POINTER }
                .map { ctx.fileTranspiler.mapType(it, wrapPointer = false) }
        val interfaceBases = listOfNotNull(starBase) + superInterfaces
        template?.let { writer.line(it) }
        // Every reference interface derives the runtime's root (ktox::KtRoot: the virtual toString, equals and hashCode a
        // reference answers, no data), so an interface-typed reference reaches the value's own, and an Any holding one
        // answers `is` - a VIRTUAL base, held once however many paths a class reaches it through.
        val rootedBases = interfaceBases + "ktox::KtRoot"
        writer.beginBlock("class $name : ${rootedBases.joinToString(", ") { "public virtual $it" }}")
        writer.dedent()
        writer.line("public:")
        writer.indent()
        for (decl in functions) {
            val returnType = ctx.fileTranspiler.resolvedReturnType(decl)
            val params = ctx.fileTranspiler.buildParamList(decl)
            // The name its implementors and its calls name it by (core's member emission). An `operator fun invoke` is
            // the call operator, as it is on a class (CppFunctionTranspiler): `h(4)` on a Handler reference did not
            // compile against a member named `invoke`; the name answers too, as a class's does.
            val emittedName = decl.memberEmission()?.name ?: decl.declaredNativeName() ?: decl.name ?: "unknown"
            val callOperator = emittedName == "invoke" && decl.isMemberOperatorInvoke()
            val funcName = if (callOperator) "operator()" else emittedName
            if (callOperator && functions.firstOrNull { it.isMemberOperatorInvoke() } == decl) {
                writer.line("template <typename... A> auto invoke(A&&... a) -> decltype((*this)(std::forward<A>(a)...)) {")
                writer.line("    return (*this)(std::forward<A>(a)...);")
                writer.line("}")
            }
            val body = decl.bodyExpression
            if (body != null && iface.typeParameters.isEmpty() && decl.typeParameters.isEmpty() &&
                decl.name !in INTERFACE_ANY_MEMBERS
            ) {
                // A DEFAULT body: declared virtual here and defined after the interface (CppFileTranspiler
                // .deferDefinition), where `super<Greeter>.greet()` in an implementor reaches it as `Greeter::greet()`;
                // implementors that do not override take their copies as before. A generic one stays pure.
                val savedOwner = ctx.fileTranspiler.outOfLineOwner
                val savedAfter = ctx.fileTranspiler.outOfLineAfter
                ctx.fileTranspiler.outOfLineOwner = name
                ctx.fileTranspiler.outOfLineAfter = name
                bodiedMember(
                    context,
                    iface,
                    "$returnType $funcName(${ctx.fileTranspiler.buildParamList(decl, withDefaults = false)})",
                    declaredAs = "virtual $returnType $funcName($params)",
                ) { ex, cx, w ->
                    if (body is KtBlockExpression) ex.transpileBlock(body, cx) else w.line("return ${ex.asExpression(body, cx)};")
                }
                ctx.fileTranspiler.outOfLineOwner = savedOwner
                ctx.fileTranspiler.outOfLineAfter = savedAfter
                continue
            }
            writer.line("virtual $returnType $funcName($params) = 0;")
        }
        // The interface's PROPERTIES are virtual accessors - what an interface-typed reference reads (`getName()`),
        // what an implementing class's override field answers, and what a delegating class forwards. Without them,
        // `Wrapped : Greeter by inner` forwarded to a getName() nothing declared.
        for (prop in properties) {
            val propType = prop.typeReference?.text?.let { ctx.fileTranspiler.mapType(it) } ?: "auto"
            val propName = prop.declaredNativeName() ?: prop.name ?: continue
            val capName = propName.replaceFirstChar { it.uppercaseChar() }
            val getterBody = prop.getter?.bodyExpression
            if (getterBody != null && iface.typeParameters.isEmpty()) {
                // A getter BODY is the interface's default, defined after it as a default function is: `super.shade` in
                // an implementor reaches it as `Colored::getShade()`.
                val savedOwner = ctx.fileTranspiler.outOfLineOwner
                val savedAfter = ctx.fileTranspiler.outOfLineAfter
                ctx.fileTranspiler.outOfLineOwner = name
                ctx.fileTranspiler.outOfLineAfter = name
                bodiedMember(context, iface, "$propType get$capName() const", declaredAs = "virtual $propType get$capName() const") { ex, cx, w ->
                    if (getterBody is KtBlockExpression) ex.transpileBlock(getterBody, cx) else w.line("return ${ex.asExpression(getterBody, cx)};")
                }
                ctx.fileTranspiler.outOfLineOwner = savedOwner
                ctx.fileTranspiler.outOfLineAfter = savedAfter
            } else {
                writer.line("virtual $propType get$capName() const = 0;")
            }
            if (prop.isVar) writer.line("virtual void set$capName($propType value) = 0;")
        }
        // The interface's COMPANION: its members are the interface's statics, declared in the class as a class's
        // companion members are (the base emitted them after the class, outside it). A function's body stands after
        // the last class of the file: `fun make(v: Int): Contract = Plain(v)` builds an implementor declared below the
        // interface, which nothing before it can name.
        for (companion in iface.companionObjects) {
            for (member in companion.declarations) {
                if (member !is KtNamedFunction) {
                    context.transpileDefault(member)
                    continue
                }
                val returnType = ctx.fileTranspiler.resolvedReturnType(member)
                val funcName = member.declaredNativeName() ?: member.name ?: continue
                val savedOwner = ctx.fileTranspiler.outOfLineOwner
                val savedAfter = ctx.fileTranspiler.outOfLineAfter
                ctx.fileTranspiler.outOfLineOwner = name
                ctx.fileTranspiler.outOfLineAfter = ctx.fileTranspiler.lastEmittedClassifierName ?: name
                bodiedMember(
                    context,
                    iface,
                    "$returnType $funcName(${ctx.fileTranspiler.buildParamList(member, withDefaults = false)})",
                    declaredAs = "static $returnType $funcName(${ctx.fileTranspiler.buildParamList(member)})",
                ) { ex, cx, w ->
                    val body = member.bodyExpression
                    when {
                        body is KtBlockExpression -> ex.transpileBlock(body, cx)
                        body != null && returnType == "void" -> w.line("${ex.asExpression(body, cx)};")
                        body != null -> w.line("return ${ex.asExpression(body, cx)};")
                    }
                }
                ctx.fileTranspiler.outOfLineOwner = savedOwner
                ctx.fileTranspiler.outOfLineAfter = savedAfter
            }
        }
        writer.line("virtual ~$name() = default;")
        writer.endBlock(";")
        writer.line()
        // The object a function value converted to a `fun interface` is (core's SamConversion): its one method runs
        // the function. Only for the shape CppExpressionTranspiler.samConversion renders — no type parameters and no
        // default members (interface members here are all pure virtual).
        val method = functions.singleOrNull()
        if (iface.hasModifier(KtTokens.FUN_KEYWORD) && method != null && method.bodyExpression == null) {
            val returnType = ctx.fileTranspiler.resolvedReturnType(method)
            val params = ctx.fileTranspiler.buildParamList(method)
            val methodName = method.declaredNativeName() ?: method.name ?: "unknown"
            val args = method.valueParameters.joinToString(", ") { it.name ?: "_" }
            // A GENERIC interface's adapter is a template over its type parameters too (`ktox_sam_Check<T, F>`).
            val typeParams = iface.typeParameters.mapNotNull { it.name }
            val templateHead = (typeParams.map { "typename $it" } + "typename F").joinToString(", ")
            val base = if (typeParams.isEmpty()) name else "$name<${typeParams.joinToString(", ")}>"
            val adapter = if (typeParams.isEmpty()) "ktox_sam_$name<F>" else "ktox_sam_$name<${typeParams.joinToString(", ")}, F>"
            writer.line("template <$templateHead>")
            writer.beginBlock("class ktox_sam_$name : public $base, public ktox::KtObject")
            writer.dedent()
            writer.line("public:")
            writer.indent()
            writer.line("F fn;")
            writer.line("explicit ktox_sam_$name(F fn) : fn(std::move(fn)) {}")
            writer.line("$returnType $methodName($params) override { return fn($args); }")
            writer.endBlock(";")
            writer.line()
            writer.line("template <$templateHead>")
            writer.line("std::shared_ptr<$base> ktox_sam_${name}_of(F fn) { return std::make_shared<$adapter>(std::move(fn)); }")
            writer.line()
        }
    }

    override fun transpileEnumClassDeclaration(
        enum: KtClass,
        name: String,
        context: TranspilerContext,
    ) {
        val writer = context.writer as? CppWriter ?: return
        val entries = enum.body?.enumEntries ?: emptyList()
        // Unless the file defined it ahead (an enum whose entries are constructed: CppFileTranspiler).
        if (name !in (context as? CppFileTranspiler.CppTranspilerContext)?.fileTranspiler?.enumsDefinedAhead.orEmpty()) {
            writer.beginBlock("enum class $name")
            entries.forEachIndexed { i, entry ->
                val entryName = entry.declaredNativeName() ?: entry.name
                val comma = if (i < entries.lastIndex) "," else ""
                writer.line("$entryName$comma")
            }
            writer.endBlock(";")
            writer.line()
        }

        // What Kotlin knows about an entry and a C++ enumerator does not: its NAME and its position. `name`,
        // `ordinal` and every string form of an enum read these, and without them the emitted code did not compile
        // at all ("member reference base type is not a structure or union"). An entry written under a
        // `@NativeName` keeps answering the name Kotlin declared, which is what Kotlin prints.
        val declared = entries.map { (it.declaredNativeName() ?: it.name) to (it.name ?: "") }
        if (declared.isNotEmpty()) {
            writer.beginBlock("inline std::string ${name}_name($name value)")
            writer.beginBlock("switch (value)")
            declared.forEach { (enumerator, kotlinName) -> writer.line("case $name::$enumerator: return \"$kotlinName\";") }
            writer.endBlock()
            writer.line("return \"\";")
            writer.endBlock()
            // What ktox::toString prints an enum value by (found by ADL): its entry's name, as Kotlin prints it.
            writer.line("inline std::string ktox_enum_name($name value) { return ${name}_name(value); }")
            // What ktox::toString prints an entry as (found by ADL): its toString, defined at the end of the file's
            // namespace, after a toString the enum declares (CppFileTranspiler).
            writer.line("inline std::string ktox_enum_string($name value);")
            writer.line()
            writer.beginBlock("inline int32_t ${name}_ordinal($name value)")
            writer.beginBlock("switch (value)")
            declared.forEachIndexed { index, (enumerator, _) -> writer.line("case $name::$enumerator: return $index;") }
            writer.endBlock()
            writer.line("return -1;")
            writer.endBlock()
            // Defined once, after what it answers with: an enum nested in an object is emitted inside the object's struct,
            // where a member function is never declared twice.
            writer.line("inline int32_t ktox_enum_ordinal($name value) { return ${name}_ordinal(value); }")
            writer.line()
            // The synthetic statics, `values()` and `valueOf(name)`, as free functions beside the enum - an enum class
            // has no statics of its own, and a call site reaches these by name (`Color.values()` did not compile).
            writer.beginBlock("inline ktox::List<$name> ${name}_values()")
            writer.line("return {${declared.joinToString(", ") { (enumerator, _) -> "$name::$enumerator" }}};")
            writer.endBlock()
            writer.line()
            writer.beginBlock("inline $name ${name}_valueOf(const std::string& name)")
            writer.beginBlock("for (auto&& entry : ${name}_values())")
            writer.line("if (${name}_name(entry) == name) return entry;")
            writer.endBlock()
            writer.line("throw ktox::IllegalArgumentException(\"No enum constant $name.\" + name);")
            writer.endBlock()
            writer.line()
            // What ktox::enumValues<T>() and enumValueOf<T>(name) answer for this enum (found by ADL), through a reified T.
            writer.line("inline ktox::List<$name> ktox_enum_values($name) { return ${name}_values(); }")
            writer.line("inline $name ktox_enum_valueOf($name, const std::string& name) { return ${name}_valueOf(name); }")
            writer.line()
            // A CONSTRUCTOR property of the enum is a value-keyed sidecar, `Op_symbol(entry)`, answering the argument
            // the entry was declared with (core's ENUM_PROPERTY_READ routes the reads here) - an enumerator carries no
            // fields. lua and JS keep it on the entry's table.
            val expr = context.expressionTranspiler as? CppExpressionTranspiler
            val fileTranspiler = (context as? CppFileTranspiler.CppTranspilerContext)?.fileTranspiler
            val parameters = enum.primaryConstructorParameters.filter { it.hasValOrVar() }
            // An enum whose entries are CONSTRUCTED (core's ENUM_CONSTRUCTION) keeps every property it stores in a slot
            // per entry, which the function each entry's constructor became fills: the enum's construction runs them
            // once, in the order the entries are declared, before any value is read, as Kotlin builds the entries when
            // the enum is first used. An enumerator carries no fields; without the slots and the run, the function the
            // constructor became wrote into nothing C++ declared.
            val construction = enum.getUserData(KtoxLoweringPass.ENUM_CONSTRUCTION)
            if (construction != null && expr != null && fileTranspiler != null) {
                for (stored in construction.stored) {
                    val type = construction.storedTypes[stored]?.let { fileTranspiler.mapType(it) } ?: continue
                    writer.beginBlock("inline $type& ${name}_$stored($name value)")
                    writer.line("static $type slots[${declared.size}] {};")
                    writer.line("${name}___ktox_construct();")
                    writer.line("return slots[${name}_ordinal(value)];")
                    writer.endBlock()
                    writer.line()
                }
                writer.beginBlock("inline void ${name}___ktox_construct()")
                writer.line("static bool started = false;")
                writer.line("if (started) return;")
                writer.line("started = true;")
                for (entry in construction.entries) {
                    val enumerator = entries.firstOrNull { it.name == entry.entry }?.let { it.declaredNativeName() ?: it.name } ?: entry.entry
                    val arguments = entry.arguments.map { argument -> argument?.let { expr.asExpression(it, context) } ?: "{}" }.dropLastWhile { it == "{}" }
                    val function = entry.initializer.declaredExtensionFreeName() ?: "${name}_${entry.initializer.name}"
                    writer.line("$function(${(listOf("$name::$enumerator") + arguments).joinToString(", ")});")
                }
                writer.endBlock()
                writer.line()
            } else if (expr != null && fileTranspiler != null) {
                for ((index, parameter) in parameters.withIndex()) {
                    val propName = parameter.name ?: continue
                    val type = parameter.typeReference?.text?.let { fileTranspiler.mapType(it) } ?: "auto"
                    writer.beginBlock("inline $type ${name}_$propName($name value)")
                    writer.beginBlock("switch (value)")
                    for (entry in entries) {
                        val enumerator = entry.declaredNativeName() ?: entry.name
                        val call = entry.initializerList?.initializers?.firstOrNull() as? KtSuperTypeCallEntry
                        val argument =
                            call?.valueArguments?.firstOrNull { it.getArgumentName()?.asName?.asString() == propName }
                                ?: call?.valueArguments?.filter { it.getArgumentName() == null }?.getOrNull(index)
                        val value =
                            argument?.getArgumentExpression()?.let { expr.asExpression(it, context) }
                                ?: parameter.defaultValue?.let { expr.asExpression(it, context) }
                                ?: "{}"
                        writer.line("case $name::$enumerator: return $value;")
                    }
                    writer.endBlock()
                    writer.line("return {};")
                    writer.endBlock()
                    writer.line()
                }
            }
        }
        // The enum's FACE for the interfaces it implements (core's ENUM_INTERFACES): declared here, defined at the end of
        // the file (CppEnumFaceTranspiler).
        (context as? CppFileTranspiler.CppTranspilerContext)?.fileTranspiler?.let { CppEnumFaceTranspiler.prototypes(enum, name, writer, it) }
        // The COMPANION's members (core's ENUM_COMPANION_MEMBER) are free faces beside the enum - `Color_byHex(h)`,
        // `Color_DEFAULT` - since an enum class has no statics; lua and JS keep them on the enum's table.
        for (companion in enum.companionObjects) {
            for (member in companion.declarations) {
                if (member.getUserData(KtoxLoweringPass.ENUM_COMPANION_MEMBER) != null) context.transpileDefault(member)
            }
        }
    }

    override fun transpileConstructorCall(
        call: KtCallExpression,
        context: TranspilerContext,
    ): String {
        // Kotlin's Regex(pattern[, option]) (core's REGEX_VALUE): the runtime's ktox::Regex over std::regex.
        call.getUserData(KtoxLoweringPass.REGEX_VALUE)?.let { flags ->
            val pattern =
                call.valueArguments.firstOrNull()?.getArgumentExpression()?.let { context.expressionTranspiler.asExpression(it, context) } ?: "\"\""
            return "ktox::Regex($pattern${if (flags.isEmpty()) "" else ", \"$flags\""})"
        }
        val callee = call.calleeExpression?.text ?: ""
        val args =
            call.valueArguments.joinToString(", ") {
                it.getArgumentExpression()?.let { e ->
                    context.expressionTranspiler.asExpression(e, context)
                } ?: ""
            }
        return "$callee($args)"
    }

    override fun transpileConstructorParamInit(
        param: KtParameter,
        access: PropertyAccessInfo,
        paramName: String,
        context: TranspilerContext,
    ) {
        // Plain field params are initialized via the C++ init list, not the constructor body.
        if (!access.isFunctionCall) return
        val writer = context.writer as? CppWriter ?: return
        writer.line("this->${access.name}($paramName);")
    }
}
