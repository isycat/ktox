package com.isycat.ktox.cpp.transpiler

import com.isycat.ktox.core.KtoxLoweringPass
import com.isycat.ktox.core.declaredExtensionFreeName
import com.isycat.ktox.core.declaredNativeName
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtProperty

/**
 * An enum's FACE: the object that answers, for one entry, the interfaces the enum implements (core's ENUM_INTERFACES).
 * A value of an interface's type is a reference here and an entry is a bare enumerator, so an entry entering a slot
 * typed by one of its interfaces (core's ENUM_INTO_SUPERTYPE) becomes its face - one object per entry, made the first
 * time it is asked for, so an entry boxed twice is the same object, as Kotlin's entry is one object - and a check or
 * cast against the enum on an interface-typed reference asks the face (ktox::EnumBox).
 *
 * The face class derives the interfaces the enum names and `ktox::EnumBox<E>`, and overrides what the enum answers for
 * its entries (core's ENUM_ENTRY_MEMBERS): an own function by the free function core moved it to, a constructor or
 * stored property by the enum's sidecar, a getter property by the free getter. A DEFAULT the enum takes is the
 * interface's own definition, which the face inherits; a call to it on the enum's own type reaches the free function
 * core named for it ([com.isycat.ktox.core.EnumInheritedDefault.freeName]), defined here to run the interface's
 * definition on the face - qualified, so a default the entries override only in part (`price__inherited`) does not
 * dispatch back to the member that switches on the entry.
 *
 * Declared beside the enum ([prototypes]: the face's factories and the free functions, so a use before the interfaces
 * and the moved-out functions are complete compiles) and defined at the end of the file ([definitions]), after
 * everything the face forwards to.
 */
internal object CppEnumFaceTranspiler {
    /** The free function that answers [supertype] for an entry of [enumName]: `Suit__as_Labelled(value)`. */
    fun asFunction(
        enumName: String,
        supertype: String,
    ): String = "${enumName}__as_$supertype"

    private fun faceClass(enumName: String): String = "${enumName}__Face"

    /** The interfaces of [enum] its face derives: the ones the enum names itself, among core's ENUM_INTERFACES. */
    private fun directInterfaces(
        enum: KtClass,
        all: List<String>,
    ): List<String> {
        val named =
            enum.superTypeListEntries.mapNotNull { entry ->
                entry.typeReference?.text?.substringBefore('<')?.substringAfterLast('.')?.trim()
            }
        return all.filter { it in named }.ifEmpty { all }
    }

    /** The interface default [inherited] runs, among the defaults core says [enum] owes (OWED_INTERFACE_DEFAULTS). */
    private fun owedDefault(
        enum: KtClass,
        inherited: com.isycat.ktox.core.EnumInheritedDefault,
    ): com.isycat.ktox.core.InterfaceDefaultMember? =
        enum.getUserData(KtoxLoweringPass.OWED_INTERFACE_DEFAULTS).orEmpty().firstOrNull { it.emittedName == inherited.member }

    /** The signature of the free function that runs the default [inherited] for an entry: return type and parameters. */
    private fun inheritedSignature(
        enum: KtClass,
        inherited: com.isycat.ktox.core.EnumInheritedDefault,
        fileTranspiler: CppFileTranspiler,
        withDefaults: Boolean,
    ): Pair<String, String>? {
        val owed = owedDefault(enum, inherited) ?: return null
        val fn = owed.function
        return if (fn != null) {
            fileTranspiler.resolvedReturnType(fn) to fileTranspiler.buildParamList(fn, withDefaults = withDefaults)
        } else {
            val property = owed.declaration as? KtProperty ?: return null
            val type = property.typeReference?.text?.let { fileTranspiler.mapType(it) } ?: return null
            type to ""
        }
    }

    /** The arguments the free function hands the face's member: each parameter by the name its definition gives it. */
    private fun forwardedArguments(
        fn: KtNamedFunction,
        fileTranspiler: CppFileTranspiler,
    ): String =
        fn.valueParameters.joinToString(", ") { param ->
            val name = param.name ?: "_"
            if (param.getUserData(KtoxLoweringPass.DEFAULT_IN_CALLEE) == true) fileTranspiler.calleeDefaultParameterName(name) else name
        }

    /** Declares, beside the enum, the face's factories and the free functions for the defaults it takes. */
    fun prototypes(
        enum: KtClass,
        enumName: String,
        writer: CppWriter,
        fileTranspiler: CppFileTranspiler,
    ) {
        val interfaces = enum.getUserData(KtoxLoweringPass.ENUM_INTERFACES).orEmpty()
        if (interfaces.isEmpty()) return
        for (face in interfaces) {
            val type = fileTranspiler.mapType(face, wrapPointer = false)
            writer.line("inline std::shared_ptr<$type> ${asFunction(enumName, face)}($enumName value);")
            // The runtime's hook (found by ADL): a List or a Set of the entries converting to one of the interface.
            writer.line("inline std::shared_ptr<$type> ktox_enum_face($enumName value, $type*);")
        }
        for (member in enum.getUserData(KtoxLoweringPass.ENUM_ENTRY_MEMBERS).orEmpty()) {
            val inherited = member.inherited ?: continue
            val (returnType, params) = inheritedSignature(enum, inherited, fileTranspiler, withDefaults = true) ?: continue
            writer.line("inline $returnType ${inherited.freeName}($enumName value${if (params.isEmpty()) "" else ", $params"});")
        }
        writer.line()
    }

    /** Defines, at the end of the file, the face class, its factories and the free functions for the defaults. */
    fun definitions(
        enum: KtClass,
        enumName: String,
        writer: CppWriter,
        fileTranspiler: CppFileTranspiler,
    ) {
        val interfaces = enum.getUserData(KtoxLoweringPass.ENUM_INTERFACES).orEmpty()
        if (interfaces.isEmpty()) return
        val entries = enum.body?.enumEntries.orEmpty()
        if (entries.isEmpty()) return
        val face = faceClass(enumName)
        val bases = directInterfaces(enum, interfaces).map { "public ${fileTranspiler.mapType(it, wrapPointer = false)}" } + "public ktox::EnumBox<$enumName>"
        writer.beginBlock("class $face : ${bases.joinToString(", ")}")
        writer.dedent()
        writer.line("public:")
        writer.indent()
        writer.line("explicit $face($enumName value) : ktox::EnumBox<$enumName>(value) {}")
        writer.beginBlock("static std::shared_ptr<$face> of($enumName value)")
        writer.line("static std::shared_ptr<$face> faces[${entries.size}];")
        writer.line("auto& face = faces[${enumName}_ordinal(value)];")
        writer.line("if (!face) face = std::make_shared<$face>(value);")
        writer.line("return face;")
        writer.endBlock()
        val construction = enum.getUserData(KtoxLoweringPass.ENUM_CONSTRUCTION)
        val constructorParameters = enum.primaryConstructorParameters.filter { it.hasValOrVar() }
        val getters = enum.containingKtFile.declarations.filterIsInstance<KtProperty>().filter { it.getUserData(KtoxLoweringPass.ENUM_GETTER_PROPERTY) === enum }
        for (member in enum.getUserData(KtoxLoweringPass.ENUM_ENTRY_MEMBERS).orEmpty()) {
            val name = member.names.firstOrNull() ?: continue
            val function = member.function
            val stored = member.constructorProperty
            val getter = member.getter
            when {
                function != null -> {
                    val returnType = fileTranspiler.resolvedReturnType(function)
                    val params = fileTranspiler.buildParamList(function, withDefaults = false)
                    val free = function.declaredExtensionFreeName() ?: "${enumName}_${function.name}"
                    val arguments = listOf("this->value") + function.valueParameters.map { it.name ?: "_" }
                    val call = "$free(${arguments.joinToString(", ")})"
                    writer.line("$returnType $name($params) override { ${if (returnType == "void") "$call;" else "return $call;"} }")
                }
                stored != null -> {
                    val type =
                        construction?.storedTypes?.get(stored)?.let { fileTranspiler.mapType(it) }
                            ?: constructorParameters.firstOrNull { it.name == stored }?.typeReference?.text?.let { fileTranspiler.mapType(it) }
                            ?: continue
                    if (member.writes) {
                        writer.line("void $name($type value) override { ${enumName}_$stored(this->value) = value; }")
                    } else {
                        writer.line("$type $name() const override { return ${enumName}_$stored(this->value); }")
                    }
                }
                getter != null -> {
                    val property = getters.firstOrNull { "${enumName}_${it.declaredNativeName() ?: it.name}" == getter } ?: continue
                    val type =
                        property.typeReference?.text?.let { fileTranspiler.mapType(it) }
                            ?: property.getUserData(KtoxLoweringPass.INFERRED_PROPERTY_TYPE)?.let { fileTranspiler.mapType(it) }
                            ?: continue
                    writer.line("$type $name() const override { return $getter(this->value); }")
                }
            }
        }
        // Kotlin's Any on an entry held as its interface: its string form, the same entry, its position.
        writer.line("std::string toString() override { return ktox_enum_string(this->value); }")
        writer.line("bool equals(std::optional<ktox::Any> other) override { return this->holdsSame(other); }")
        writer.line("int32_t hashCode() override { return ${enumName}_ordinal(this->value); }")
        writer.endBlock(";")
        writer.line()
        for (supertype in interfaces) {
            val type = fileTranspiler.mapType(supertype, wrapPointer = false)
            writer.line("inline std::shared_ptr<$type> ${asFunction(enumName, supertype)}($enumName value) { return $face::of(value); }")
            writer.line("inline std::shared_ptr<$type> ktox_enum_face($enumName value, $type*) { return $face::of(value); }")
        }
        for (member in enum.getUserData(KtoxLoweringPass.ENUM_ENTRY_MEMBERS).orEmpty()) {
            val inherited = member.inherited ?: continue
            val owed = owedDefault(enum, inherited) ?: continue
            val (returnType, params) = inheritedSignature(enum, inherited, fileTranspiler, withDefaults = false) ?: continue
            val declaring = fileTranspiler.mapType(inherited.interfaceName, wrapPointer = false)
            val arguments = owed.function?.let { forwardedArguments(it, fileTranspiler) }.orEmpty()
            val call = "$face::of(value)->$declaring::${inherited.member}($arguments)"
            writer.line(
                "inline $returnType ${inherited.freeName}($enumName value${if (params.isEmpty()) "" else ", $params"}) " +
                    "{ ${if (returnType == "void") "$call;" else "return $call;"} }",
            )
        }
        writer.line()
    }
}
