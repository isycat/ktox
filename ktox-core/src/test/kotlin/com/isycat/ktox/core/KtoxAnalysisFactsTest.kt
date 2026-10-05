package com.isycat.ktox.core

import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtBinaryExpressionWithTypeRHS
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtCallableReferenceExpression
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtTypeReference
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The frontend facts the lowering keys its stdlib and receiver decisions on, asked directly of
 * the descriptors: which callees are the standard library's, which receivers it owns outright,
 * which constructions and type references are the runtime's, which bare references bind an
 * extension through the innermost `this`, and which implicit `this` a bare member call
 * dispatches on. Each is pinned for the stdlib shape AND the program's own shape of the same
 * spelling — a program class named `List` or `CharSequence`, a program `max`, a program
 * `operator fun invoke` — because the name-keyed checks these replaced could not tell them apart.
 */
class KtoxAnalysisFactsTest {
    private lateinit var parser: KotlinParser
    private lateinit var tempDir: File
    private lateinit var file: KtFile

    @Before
    fun setUp() {
        parser = KotlinParser()
        tempDir = Files.createTempDirectory("ktox-analysis-facts").toFile()
        file = parser.parseFile(File(tempDir, "Facts.kt").apply { writeText(SOURCE.trimIndent()) })
    }

    @After
    fun tearDown() {
        parser.close()
        tempDir.deleteRecursively()
    }

    private inline fun <reified T : KtExpression> expression(text: String): T =
        file.collectDescendantsOfType<T>().first { it.text == text }

    private fun receiverOf(dotted: String): KtExpression = expression<KtDotQualifiedExpression>(dotted).receiverExpression

    private fun call(text: String): KtCallExpression = expression(text)

    private fun binary(text: String): KtBinaryExpression = expression(text)

    private fun castType(text: String): KtTypeReference = expression<KtBinaryExpressionWithTypeRHS>(text).right!!

    private fun referenceIn(function: String): KtCallableReferenceExpression =
        file
            .collectDescendantsOfType<KtNamedFunction>()
            .first { it.name == function }
            .collectDescendantsOfType<KtCallableReferenceExpression>()
            .first()

    private fun classNamed(name: String): KtClassOrObject = file.collectDescendantsOfType<KtClassOrObject>().first { it.name == name }

    @Test
    fun `a receiver the standard library owns is a scalar or a collection, map or sequence classifier of the runtime's`() {
        for (owned in listOf("xs.isEmpty()", "m.isEmpty()", "hm.isEmpty()", "seq.count()", "s.isEmpty()", "n.toString()")) {
            assertTrue(KtoxAnalysis.isStandardLibraryOwnedReceiver(receiverOf(owned)), "$owned is the stdlib's receiver")
        }
        for (own in listOf("cs.toString()", "ring.count()", "any.toString()", "cmp.compareTo(1)", "arr.count()")) {
            assertFalse(KtoxAnalysis.isStandardLibraryOwnedReceiver(receiverOf(own)), "$own is not a receiver the stdlib owns outright")
        }
    }

    @Test
    fun `a call is the standard library's by its descriptor, never through a value or a program declaration`() {
        assertTrue(KtoxAnalysis.resolvesToStandardLibrary(call("listOf(1)")))
        assertTrue(KtoxAnalysis.resolvesToStandardLibrary(call("truncate(2.5)")), "an explicit kotlin.math import is still the stdlib's function")
        assertFalse(KtoxAnalysis.resolvesToStandardLibrary(call("max(1, 2)")), "the program's own max")
        assertFalse(KtoxAnalysis.resolvesToStandardLibrary(call("total()")), "the program's own extension on a stdlib type")
        assertFalse(KtoxAnalysis.resolvesToStandardLibrary(call("fn(3)")), "a call through a function value is the value's")
        assertFalse(KtoxAnalysis.resolvesToStandardLibrary(call("d(3)")), "a call through the program's invoke operator")
        assertTrue(KtoxAnalysis.infixResolvesToStandardLibrary(binary("0 until 9")))
        assertTrue(KtoxAnalysis.infixResolvesToStandardLibrary(binary("0 until 9 step 3")))
        assertFalse(KtoxAnalysis.infixResolvesToStandardLibrary(binary("ruler step 2")), "the program's own infix step")
    }

    @Test
    fun `a construction is the runtime's by the constructed class, through a typealias too`() {
        assertEquals(true, KtoxAnalysis.constructsRuntimeOwnedClass(call("Pair(1, 2)")))
        assertEquals(true, KtoxAnalysis.constructsRuntimeOwnedClass(call("HashMap<String, Int>()")), "the JDK's class behind the alias")
        assertEquals(true, KtoxAnalysis.constructsRuntimeOwnedClass(call("ArrayList<Int>()")))
        assertEquals(true, KtoxAnalysis.constructsRuntimeOwnedClass(call("StringBuilder()")))
        assertEquals(false, KtoxAnalysis.constructsRuntimeOwnedClass(call("Bag()")), "the program's own class")
        assertNull(KtoxAnalysis.constructsRuntimeOwnedClass(call("listOf(1)")), "not a constructor")
    }

    @Test
    fun `a type reference is the runtime's by its classifier and a type parameter is nobody's`() {
        assertEquals(true, KtoxAnalysis.isRuntimeOwnedType(castType("any as? String")))
        assertEquals(true, KtoxAnalysis.isRuntimeOwnedType(castType("any as? List<Int>")))
        assertEquals(true, KtoxAnalysis.isRuntimeOwnedType(castType("any as? HashMap<String, Int>")))
        assertEquals(false, KtoxAnalysis.isRuntimeOwnedType(castType("any as? Bag")))
        assertEquals(false, KtoxAnalysis.isRuntimeOwnedType(castType("any as? CharSequence")), "the program's class named like a built-in")
        assertNull(KtoxAnalysis.isRuntimeOwnedType(castType("x as? T")))
    }

    @Test
    fun `a bare reference binds an extension through the innermost this or not at all`() {
        assertEquals(true, KtoxAnalysis.bareExtensionReferenceBindsInnermostThis(referenceIn("own")), "the class is of the receiver type")
        assertEquals(true, KtoxAnalysis.bareExtensionReferenceBindsInnermostThis(referenceIn("viaExt")), "the extension body's receiver")
        assertEquals(false, KtoxAnalysis.bareExtensionReferenceBindsInnermostThis(referenceIn("viaOuter")), "an outer class's this is not the innermost")
        assertNull(KtoxAnalysis.bareExtensionReferenceBindsInnermostThis(referenceIn("ownMember")), "a member reference")
        assertNull(KtoxAnalysis.bareExtensionReferenceBindsInnermostThis(referenceIn("ownTop")), "a top-level function reference")
    }

    @Test
    fun `a function value's invoke is told by its descriptor from the program's own invoke operator`() {
        assertTrue(KtoxAnalysis.invokesReceiverFunctionValue(call("ctxFn()")), "a receiver function value called on its receiver")
        assertFalse(KtoxAnalysis.invokesReceiverFunctionValue(call("fn(3)")), "a plain function value")
        assertFalse(KtoxAnalysis.invokesReceiverFunctionValue(call("d(3)")), "the program's invoke operator")
        assertEquals("Doubler", KtoxAnalysis.operatorInvokeOwner(call("d(3)")))
        assertNull(KtoxAnalysis.operatorInvokeOwner(call("fn(3)")), "a function type's invoke is a plain call")
        assertNull(KtoxAnalysis.operatorInvokeOwner(call("invoke(4)")), "an explicit invoke is already a method call")
    }

    @Test
    fun `a bare member call names the class whose implicit this it dispatches on`() {
        val briefing = classNamed("Briefing")
        assertSame(briefing, KtoxAnalysis.resolvedCallee(call("objective(\"b\")"))?.implicitReceiverClass, "the class's own inherited member")
        assertSame(briefing, KtoxAnalysis.resolvedCallee(call("objective(\"d\")"))?.implicitReceiverClass, "the outer class's this from an inner class")
        assertNull(KtoxAnalysis.resolvedCallee(call("total()"))?.implicitReceiverClass, "a receiver the call spells")
    }

    @Test
    fun `a top-level callee is named by its own descriptor and is free of every receiver`() {
        val plain = KtoxAnalysis.resolvedCallee(call("signalTop(\"x\")"))
        val hooked = KtoxAnalysis.resolvedCallee(call("signalTop(Hook(\"h\"))"))
        assertEquals("signalTop", plain?.topLevelEmission, "the unannotated overload keeps its Kotlin name")
        assertEquals("hooked", hooked?.topLevelEmission, "the annotated overload takes its @NativeName")
        assertTrue(plain?.isFree == true && hooked?.isFree == true, "a top-level callee is free")
        assertNull(KtoxAnalysis.resolvedCallee(call("objective(\"b\")"))?.topLevelEmission, "a member has no top-level name")
        assertEquals(false, KtoxAnalysis.resolvedCallee(call("objective(\"b\")"))?.isFree, "a member is not free")
        assertNull(KtoxAnalysis.resolvedCallee(call("f()"))?.topLevelEmission, "an extension has no top-level name")
    }

    @Test
    fun `a bare call's implicit receiver is the this the frontend bound, innermost or not`() {
        val briefing = classNamed("Briefing")
        val own = KtoxAnalysis.implicitReceiverBindingOf(call("objective(\"b\")"))
        assertSame(briefing, own?.owner, "the class's own this")
        assertEquals(true, own?.innermost, "nothing rebinds this in a method body")
        val outer = KtoxAnalysis.implicitReceiverBindingOf(call("objective(\"d\")"))
        assertSame(briefing, outer?.owner, "the outer class's this from an inner class")
        assertEquals(false, outer?.innermost, "the inner class's this is the innermost")
        val block = KtoxAnalysis.implicitReceiverBindingOf(call("objective(\"r\")"))
        assertTrue(block?.owner is org.jetbrains.kotlin.psi.KtFunctionLiteral, "the block's own receiver, a lambda literal")
        assertEquals(true, block.innermost)
        val throughReceiverValue = KtoxAnalysis.implicitReceiverBindingOf(call("fn()"))
        assertTrue(throughReceiverValue?.owner is KtNamedFunction, "a receiver function value called bare in an extension body: the extension's own receiver")
        assertEquals(true, throughReceiverValue?.extension)
        assertEquals(true, throughReceiverValue?.throughValue)
        val throughValue = KtoxAnalysis.implicitReceiverBindingOf(call("cb(5)"))
        assertSame(briefing, throughValue?.owner, "a function-typed property's receiver")
        assertEquals(true, throughValue?.throughValue, "called through the stored value")
        val extension = KtoxAnalysis.implicitReceiverBindingOf(call("f()"))
        assertSame(classNamed("V"), extension?.owner, "an extension on the class's own this")
        assertEquals(true, extension?.extension)
        assertNull(KtoxAnalysis.implicitReceiverBindingOf(call("signalTop(\"x\")"))?.owner, "a top-level callee has no implicit receiver")
        assertNull(KtoxAnalysis.implicitReceiverBindingOf(call("total()"))?.owner, "a receiver the call spells")
    }

    @Test
    fun `a reference to an extension property is that property, a member reference is not`() {
        val property = KtoxAnalysis.extensionPropertyOfReference(referenceIn("viaProp"))
        assertEquals("p", property?.name, "the extension property's declaration")
        assertEquals("Base", property?.receiverTypeReference?.text)
        assertNull(KtoxAnalysis.extensionPropertyOfReference(referenceIn("ownMember")), "a member function reference")
        assertNull(KtoxAnalysis.extensionPropertyOfReference(referenceIn("own")), "an extension function reference")
    }

    @Test
    fun `an explicit invoke is the function type's own, a delegate parameter is the compiler's KProperty, a lambda parameter is typed by the frontend`() {
        assertTrue(KtoxAnalysis.invokesFunctionValue(call("invoke(3)")), "invoke on a function value")
        assertFalse(KtoxAnalysis.invokesFunctionValue(call("invoke(4)")), "the program's own invoke operator")
        val getValue = file.collectDescendantsOfType<KtNamedFunction>().first { it.name == "getValue" }
        assertEquals(true, KtoxAnalysis.isKPropertyTypeReference(getValue.valueParameters[1].typeReference!!), "KProperty<*>")
        assertEquals(false, KtoxAnalysis.isKPropertyTypeReference(getValue.valueParameters[0].typeReference!!), "Any?")
        val literal = call("each(Bag()) { b -> \"\" }").lambdaArguments.first().getLambdaExpression()!!.functionLiteral
        assertEquals("Bag", KtoxAnalysis.lambdaParameterTypeFqn(literal, 0), "the T the jar-shaped signature unifies")
        assertNull(KtoxAnalysis.lambdaParameterTypeFqn(literal, 1), "no second parameter")
    }

    private fun property(name: String): KtProperty = file.collectDescendantsOfType<KtProperty>().first { it.name == name }

    @Test
    fun `a program class's implicit invoke is a member call and an extern face's is the engine's call`() {
        assertTrue(KtoxAnalysis.operatorInvokeIsMemberCall(call("handle(1)")), "a property of a program class with invoke")
        assertTrue(KtoxAnalysis.operatorInvokeIsMemberCall(call("d(3)")), "a local of a program class with invoke")
        assertFalse(KtoxAnalysis.operatorInvokeIsMemberCall(call("dollar(\"#x\")")), "an extern (definition-suppressed) face is the engine's callable")
        assertFalse(KtoxAnalysis.operatorInvokeIsMemberCall(call("native(\"#y\")")), "a value the engine supplies is its callable, whatever its interface")
        assertTrue(KtoxAnalysis.operatorInvokeIsMemberCall(call("own(\"#z\")")), "the same interface on a value a Kotlin expression built")
        assertFalse(KtoxAnalysis.operatorInvokeIsMemberCall(call("fn(3)")), "a function type's invoke is a plain call")
        assertFalse(KtoxAnalysis.operatorInvokeIsMemberCall(call("invoke(4)")), "an explicit invoke is already a method call")
    }

    @Test
    fun `a bound member is its descriptor's beside a same-named import and an enum static is the enum's`() {
        val inherited = KtoxAnalysis.resolvedCallee(call("objective(\"i\")"))
        assertEquals(true, inherited?.isBoundMember)
        assertNull(inherited?.staticOwner, "the implicit receiver's inherited member, not the import")
        assertSame(classNamed("Imp"), inherited?.implicitReceiverClass)
        val imported = KtoxAnalysis.resolvedCallee(call("objective(\"t\")"))
        assertEquals("Reg", imported?.staticOwner?.name, "the member import binds the object's member where no this has it")
        assertEquals(true, imported?.isBoundMember)
        val values = KtoxAnalysis.resolvedCallee(call("values()"))
        assertEquals("Kind", values?.staticOwner?.name, "an enum's synthesized static is the enum table's")
        assertEquals(false, values?.staticOwner?.instanceLike)
        assertEquals(true, values?.isBoundMember)
        assertEquals(false, KtoxAnalysis.resolvedCallee(call("deco(1)"))?.isBoundMember, "an extension is not a member")
        assertEquals(false, KtoxAnalysis.resolvedCallee(call("signalTop(\"x\")"))?.isBoundMember, "a top-level function is not a member")
    }

    @Test
    fun `an extension callee carries the free face its declaration emits`() {
        assertEquals(ExtensionEmission("deco", "Base", "Base", "Base", "_Int"), KtoxAnalysis.resolvedCallee(call("deco(1)"))?.extensionEmission)
        assertEquals(ExtensionEmission("deco", "Base", "Base", "Base", "_String"), KtoxAnalysis.resolvedCallee(call("deco(\"s\")"))?.extensionEmission)
        assertEquals(
            ExtensionEmission("lone", "Base", "Base", "Base", ""),
            KtoxAnalysis.resolvedCallee(call("lone()"))?.extensionEmission,
            "a lone extension carries no suffix",
        )
        assertEquals(
            ExtensionEmission("total", "List", "List", null, ""),
            KtoxAnalysis.resolvedCallee(call("total()"))?.extensionEmission,
            "a built-in receiver names no class prefix: each language composes its own",
        )
        assertEquals(
            ExtensionEmission("bound", "Wide", "Wide", "Wide", ""),
            KtoxAnalysis.resolvedCallee(call("bound()"))?.extensionEmission,
            "a type parameter receiver reads through its bound",
        )
        assertEquals(
            ExtensionEmission("engine", "Engine", "Engine", "CEngine", ""),
            KtoxAnalysis.resolvedCallee(call("engine()"))?.extensionEmission,
            "an extern receiver's prefix is its native name",
        )
        assertNull(KtoxAnalysis.resolvedCallee(call("objective(\"i\")"))?.extensionEmission, "a member has no free face")
        assertNull(KtoxAnalysis.resolvedCallee(call("signalTop(\"x\")"))?.extensionEmission, "a top-level function has no receiver base")
    }

    @Test
    fun `an override is an operator by its descriptor and a class's interfaces are its supertype closure`() {
        val override =
            file
                .collectDescendantsOfType<KtNamedFunction>()
                .first { it.name == "invoke" && it.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.OVERRIDE_KEYWORD) }
        assertEquals(true, KtoxAnalysis.isOperator(override), "an override of `operator fun invoke` without the keyword")
        assertEquals(false, KtoxAnalysis.isOperator(file.collectDescendantsOfType<KtNamedFunction>().first { it.name == "max" }))
        assertEquals(
            listOf("Wide", "Marker", "kotlin.Comparable"),
            KtoxAnalysis.implementedInterfaceNames(classNamed("Leaf")),
            "through the superclass, transitively; the stdlib's Comparable by the qualified name an `is` check reads",
        )
        assertEquals(
            listOf("kotlin.collections.Iterable"),
            KtoxAnalysis.implementedInterfaceNames(classNamed("Ring")),
            "the stdlib's Iterable by its qualified name, never as a program interface",
        )
        assertEquals(listOf("CEngine"), KtoxAnalysis.implementedInterfaceNames(classNamed("Motor")), "an extern interface under its native name")
        assertNull(KtoxAnalysis.boundPropertyOf(expression("tag")), "a source property is its own declaration's")
        assertNull(KtoxAnalysis.boundPropertyOf(expression("size")), "the runtime's property is the lowering's")
    }

    @Test
    fun `a delegate is a map by its type's supertypes and a Delegates factory by its descriptor`() {
        assertEquals(true, KtoxAnalysis.propertyDelegateOf(property("viaMap"))?.delegateIsMap)
        assertEquals(true, KtoxAnalysis.propertyDelegateOf(property("viaHashMap"))?.delegateIsMap, "the JDK's class behind the alias")
        assertEquals(true, KtoxAnalysis.propertyDelegateOf(property("viaBound"))?.delegateIsMap, "a type parameter bounded by a Map")
        assertEquals(false, KtoxAnalysis.propertyDelegateOf(property("viaNamed"))?.delegateIsMap, "a program delegate")
        assertEquals(DelegatesFactory.OBSERVABLE, KtoxAnalysis.propertyDelegateOf(property("viaFactory"))?.factory)
        assertEquals(DelegatesFactory.VETOABLE, KtoxAnalysis.propertyDelegateOf(property("viaAlias"))?.factory, "an import alias is the same descriptor")
        assertEquals(DelegatesFactory.NOT_NULL, KtoxAnalysis.propertyDelegateOf(property("viaNotNull"))?.factory)
        assertNull(KtoxAnalysis.propertyDelegateOf(property("viaOwn"))?.factory, "a program's own factory of the name")
        assertNull(KtoxAnalysis.propertyDelegateOf(property("viaNamed"))?.factory, "a constructed delegate is no factory call")
    }

    private companion object {
        val SOURCE =
            """
            import Reg.objective
            import com.isycat.ktox.annotations.NativeName
            import com.isycat.ktox.annotations.externalSource
            import kotlin.math.truncate
            import kotlin.properties.Delegates
            import kotlin.properties.Delegates.vetoable as veto
            import kotlin.reflect.KProperty

            open class Base

            fun Base.f(): String = "ext"

            fun f(x: Int): String = "top:" + x

            class Hook(val tag: String)

            fun signalTop(hook: String, amount: Int = 1): String = "signal:" + hook

            @NativeName("hooked")
            fun signalTop(hook: Hook, amount: Int = 1): String = "hook:" + hook.tag

            val Base.p: String
                get() = "prop"

            class Named {
                operator fun getValue(thisRef: Any?, property: KProperty<*>): String = property.name
            }

            fun <T> each(value: T, fn: (T) -> String): String = fn(value)

            class Ring : Iterable<Int> {
                override fun iterator(): Iterator<Int> = listOf(1).iterator()
            }

            class CharSequence

            class Bag {
                val units: List<Int> = listOf(1, 2)
            }

            class Doubler {
                operator fun invoke(x: Int): String = "twice:" + (x * 2)
            }

            class Ctx(val n: Int)

            fun Ctx.callFn(fn: Ctx.() -> String): String = fn()

            class Ruler(val marks: Int)

            infix fun Ruler.step(n: Int): String = "ruler:" + marks + "/" + n

            fun max(a: Int, b: Int): String = "user-max:" + a + "/" + b

            fun List<Int>.total(): Int = sum()

            open class Module {
                fun objective(id: String): String = id
            }

            class Briefing : Module() {
                val cb: (Int) -> Int = { it }

                fun build(): String = objective("b")

                fun viaOther(other: Module): String = other.run { objective("r") }

                fun viaCb(): Int = cb(5)

                inner class Deep {
                    fun reach(): String = objective("d")
                }
            }

            class V : Base() {
                fun f(s: String): String = "mem:" + s

                fun own(): () -> String = ::f

                fun ownMember(): (String) -> String = ::f

                fun ownTop(): (Int) -> String = ::f

                fun viaProp(): () -> String = ::p

                fun viaExtCall(): String = f()

                inner class In {
                    fun viaOuter(): () -> String = ::f
                }
            }

            fun Base.viaExt(): () -> String = ::f

            fun <T> cast(x: Any?): T? = x as? T

            fun receivers(
                xs: List<Int>,
                m: Map<String, Int>,
                hm: HashMap<String, Int>,
                seq: Sequence<Int>,
                s: String,
                n: Int,
                cs: CharSequence,
                ring: Ring,
                any: Any,
                cmp: Comparable<Int>,
                arr: Array<Int>,
                d: Doubler,
                fn: (Int) -> String,
                ctxFn: Ctx.() -> String,
                ruler: Ruler,
            ): String {
                xs.isEmpty()
                m.isEmpty()
                hm.isEmpty()
                seq.count()
                s.isEmpty()
                n.toString()
                cs.toString()
                ring.count()
                any.toString()
                cmp.compareTo(1)
                arr.count()
                listOf(1)
                truncate(2.5)
                max(1, 2)
                xs.total()
                fn(3)
                fn.invoke(3)
                d(3)
                d.invoke(4)
                Ctx(5).ctxFn()
                each(Bag()) { b -> "" }
                signalTop("x")
                signalTop(Hook("h"))
                for (i in 0 until 9 step 3) {
                    println(i)
                }
                ruler step 2
                Pair(1, 2)
                HashMap<String, Int>()
                ArrayList<Int>()
                StringBuilder()
                Bag()
                val a = any as? String
                val b = any as? List<Int>
                val c = any as? HashMap<String, Int>
                val e = any as? Bag
                val g = any as? CharSequence
                return "" + a + b + c + e + g
            }

            class Handle {
                operator fun invoke(x: Int): String = "h:" + x
            }

            @NativeName("$")
            interface DollarStatic {
                operator fun invoke(selector: String): String
            }

            val dollar: DollarStatic = externalSource()

            interface Finder {
                operator fun invoke(selector: String): String
            }

            val native: Finder = externalSource()

            class Owner {
                val handle = Handle()

                val own: Finder = object : Finder {
                    override fun invoke(selector: String): String = selector
                }

                fun useHandle(): String = handle(1)

                fun useDollar(): String = dollar("#x")

                fun useNative(): String = native("#y")

                fun useOwn(): String = own("#z")
            }

            object Reg {
                fun objective(id: String): String = "reg:" + id
            }

            class Imp : Module() {
                fun viaMember(): String = objective("i")
            }

            fun viaRegImport(): String = objective("t")

            enum class Kind {
                A,
                B,
                ;

                fun count(): Int = values().size
            }

            fun Base.deco(x: Int): String = "int"

            fun Base.deco(s: String): String = "str"

            fun Base.lone(): String = "lone"

            class Deco : Base() {
                fun go(): String = deco(1) + deco("s") + lone()
            }

            interface Marker

            interface Wide : Marker

            open class Mid : Wide

            class Leaf : Mid(), Comparable<Leaf> {
                override fun compareTo(other: Leaf): Int = 0
            }

            fun <T : Wide> T.bound(): String = "bound"

            @NativeName("CEngine")
            interface Engine

            fun Engine.engine(): String = "engine"

            class Motor : Engine

            fun faces(leaf: Leaf, motor: Motor): String = leaf.bound() + motor.engine()

            class Mapped(src: Map<String, String>, hm: HashMap<String, String>) {
                val viaMap: String by src

                val viaHashMap: String by hm
            }

            class Holder<M : Map<String, String>>(m: M) {
                val viaBound: String by m
            }

            object MyDelegates {
                fun observable(initial: String, fn: (Any?, String, String) -> Unit): Named = Named()
            }

            class Watched {
                var viaFactory: String by Delegates.observable("i") { _, _, _ -> }

                var viaAlias: String by veto("i") { _, _, _ -> true }

                var viaNotNull: String by Delegates.notNull()

                val viaNamed: String by Named()

                val viaOwn: String by MyDelegates.observable("x") { _, _, _ -> }
            }
            """
    }
}
