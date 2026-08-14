package com.isycat.ktox.lua

import com.isycat.ktox.lua.probe.*
import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test

/** TEMPORARY probe — deleted before the task ends. */
class ZzFunctionProbeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-fn-probe").toFile()
    private val outDir = File("D:/w/ktox/build/fn-probe-lua").apply { mkdirs() }
    private val probeDir = File("D:/w/ktox/ktox-lua/src/test/kotlin/com/isycat/ktox/lua/probe")
    private val report = StringBuilder()

    private fun transpile(file: File): String {
        val transpiler = KotlinToLuaTranspiler()
        try {
            val src =
                file.readText().lineSequence()
                    .filterNot { it.startsWith("package ") }
                    .joinToString("\n")
            val tmp = File(tempDir, file.name).apply { writeText(src) }
            return transpiler.transpile(tmp, allSourceFiles = listOf(tmp))
        } finally {
            transpiler.close()
        }
    }

    private fun topic(
        fileName: String,
        cases: List<Pair<String, () -> String>>,
    ) {
        report.appendLine("===== $fileName =====")
        val lua =
            runCatching { transpile(File(probeDir, fileName)) }
                .getOrElse {
                    report.appendLine("TRANSPILE-FAILURE: ${it::class.java.name}: ${it.message}")
                    return
                }
        File(outDir, "$fileName.lua").writeText(lua)
        val globals = JsePlatform.standardGlobals()
        val lib = checkNotNull(javaClass.getResource("/ktox-lib.lua"))
        globals.load(lib.readText(), "ktox-lib.lua").call()
        val loaded =
            runCatching {
                globals.load(
                    lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString("\n"),
                    fileName,
                ).call()
            }
        if (loaded.isFailure) {
            report.appendLine("LOAD-FAILURE: ${loaded.exceptionOrNull()?.message}")
            return
        }
        for ((name, jvm) in cases) {
            val expected = runCatching { jvm() }.getOrElse { "JVM-THREW: ${it.message}" }
            val actual =
                runCatching { globals.load("return tostring($name())", "c").call().tojstring() }
                    .getOrElse { "LUA-THREW: ${it.message}" }
            report.appendLine(
                if (expected == actual) {
                    "  ok   $name = $expected"
                } else {
                    "  BAD  $name\n         kotlin: $expected\n         lua   : $actual"
                },
            )
        }
    }

    @Test
    fun probe() {
        topic(
            "ProbeDefaults.kt",
            listOf(
                "caseDefaultSimple" to ::caseDefaultSimple,
                "caseDefaultReadsParam" to ::caseDefaultReadsParam,
                "caseDefaultChain" to ::caseDefaultChain,
                "caseDefaultChainPartial" to ::caseDefaultChainPartial,
                "caseDefaultStringTemplate" to ::caseDefaultStringTemplate,
                "caseDefaultExplicitNull" to ::caseDefaultExplicitNull,
                "caseNamedOutOfOrder" to ::caseNamedOutOfOrder,
                "caseNamedSkipMiddle" to ::caseNamedSkipMiddle,
                "caseVararg" to ::caseVararg,
                "caseVarargJoin" to ::caseVarargJoin,
                "caseVarargIndexed" to ::caseVarargIndexed,
                "caseSpread" to ::caseSpread,
                "caseSpreadCount" to ::caseSpreadCount,
                "caseSpreadMixed" to ::caseSpreadMixed,
            ),
        )
        topic(
            "ProbeVarargTail.kt",
            listOf(
                "caseVarargTrailingNamed" to ::caseVarargTrailingNamed,
                "caseVarargTrailingDefault" to ::caseVarargTrailingDefault,
            ),
        )
        topic(
            "ProbeExtensions.kt",
            listOf(
                "caseExtFn" to ::caseExtFn,
                "caseExtImplicitReceiver" to ::caseExtImplicitReceiver,
                "caseExtDefaultArg" to ::caseExtDefaultArg,
                "caseExtNamedArg" to ::caseExtNamedArg,
                "caseExtProp" to ::caseExtProp,
                "caseExtVarPropSet" to ::caseExtVarPropSet,
                "caseExtVarPropCompound" to ::caseExtVarPropCompound,
                "caseExtNullable" to ::caseExtNullable,
                "caseExtRecursive" to ::caseExtRecursive,
                "caseInfixExt" to ::caseInfixExt,
                "caseInfixMemberPlainName" to ::caseInfixMemberPlainName,
                "caseInfixMemberObjectArg" to ::caseInfixMemberObjectArg,
                "caseInfixChained" to ::caseInfixChained,
                "caseExtInLambda" to ::caseExtInLambda,
            ),
        )
        topic(
            "ProbeInfixNameClash.kt",
            listOf(
                "caseInfixMemberStdlibName" to ::caseInfixMemberStdlibName,
                "caseNonInfixMemberStdlibName" to ::caseNonInfixMemberStdlibName,
            ),
        )
        topic(
            "ProbeOperators.kt",
            listOf(
                "caseOpPlus" to ::caseOpPlus,
                "caseOpMinusTimes" to ::caseOpMinusTimes,
                "caseOpUnaryMinus" to ::caseOpUnaryMinus,
                "caseOpGet" to ::caseOpGet,
                "caseOpCompare" to ::caseOpCompare,
                "caseOpContains" to ::caseOpContains,
                "caseOpInvoke" to ::caseOpInvoke,
                "caseOpDestructure" to ::caseOpDestructure,
                "caseOpIncrement" to ::caseOpIncrement,
                "caseOpPlusAssign" to ::caseOpPlusAssign,
                "caseOpSet" to ::caseOpSet,
                "caseOpExtensionTimes" to ::caseOpExtensionTimes,
                "caseOpChained" to ::caseOpChained,
                "caseOpEqualsData" to ::caseOpEqualsData,
            ),
        )
        topic("ProbeOpIterator.kt", listOf("caseOpIterator" to ::caseOpIterator))
        topic(
            "ProbeClosures.kt",
            listOf(
                "caseLocalFn" to ::caseLocalFn,
                "caseLocalFnCapturesVal" to ::caseLocalFnCapturesVal,
                "caseLocalFnRecursive" to ::caseLocalFnRecursive,
                "caseLocalFnMutatesOuter" to ::caseLocalFnMutatesOuter,
                "caseLocalFnDefaultArg" to ::caseLocalFnDefaultArg,
                "caseLocalFnNested" to ::caseLocalFnNested,
                "caseClosureLoopCapturesLoopVar" to ::caseClosureLoopCapturesLoopVar,
                "caseClosureLoopCapturesLocal" to ::caseClosureLoopCapturesLocal,
                "caseClosureLoopCapturesMutableOuter" to ::caseClosureLoopCapturesMutableOuter,
                "caseClosureMutableCounter" to ::caseClosureMutableCounter,
                "caseClosureSharedVar" to ::caseClosureSharedVar,
                "caseClosureFactoryIsolated" to ::caseClosureFactoryIsolated,
                "caseClosureCapturesParam" to ::caseClosureCapturesParam,
                "caseClosureWhileLoop" to ::caseClosureWhileLoop,
            ),
        )
        topic(
            "ProbeRefs.kt",
            listOf(
                "caseTopLevelRefPassed" to ::caseTopLevelRefPassed,
                "caseTopLevelRefInMap" to ::caseTopLevelRefInMap,
                "caseTopLevelRefStoredInVal" to ::caseTopLevelRefStoredInVal,
                "caseTwoArgRef" to ::caseTwoArgRef,
                "caseUnboundMemberRef" to ::caseUnboundMemberRef,
                "caseUnboundPropRef" to ::caseUnboundPropRef,
                "caseUnboundGetterPropRef" to ::caseUnboundGetterPropRef,
                "caseBoundRefNoArgs" to ::caseBoundRefNoArgs,
                "caseBoundRefWithArg" to ::caseBoundRefWithArg,
                "caseBoundPropRef" to ::caseBoundPropRef,
                "caseCtorRef" to ::caseCtorRef,
                "caseCompanionRef" to ::caseCompanionRef,
                "caseStdlibMemberRef" to ::caseStdlibMemberRef,
                "caseExtensionRef" to ::caseExtensionRef,
                "caseRefAsFilterPredicate" to ::caseRefAsFilterPredicate,
                "caseRefSortedBy" to ::caseRefSortedBy,
            ),
        )
        topic(
            "ProbeHigherOrder.kt",
            listOf(
                "caseInlineNonLocalReturn" to ::caseInlineNonLocalReturn,
                "caseInlineNonLocalReturnMiss" to ::caseInlineNonLocalReturnMiss,
                "caseLabeledReturn" to ::caseLabeledReturn,
                "caseInlineRunTwice" to ::caseInlineRunTwice,
                "caseReturnsFunction" to ::caseReturnsFunction,
                "caseApplyTwice" to ::caseApplyTwice,
                "caseTrailingLambdaFold" to ::caseTrailingLambdaFold,
                "caseGenericHof" to ::caseGenericHof,
                "caseHofDefaultLambdaParam" to ::caseHofDefaultLambdaParam,
                "caseLambdaStoredAndCalled" to ::caseLambdaStoredAndCalled,
                "caseHigherOrderReturningHigherOrder" to ::caseHigherOrderReturningHigherOrder,
                "caseFunctionTypeParamNamed" to ::caseFunctionTypeParamNamed,
                "caseLambdaWithTwoParamsNamed" to ::caseLambdaWithTwoParamsNamed,
            ),
        )
        topic(
            "ProbeNonLocalForEach.kt",
            listOf("caseForEachNonLocalReturn" to ::caseForEachNonLocalReturn),
        )
        topic(
            "ProbeScope.kt",
            listOf(
                "caseApply" to ::caseApply,
                "caseApplyChain" to ::caseApplyChain,
                "caseAlso" to ::caseAlso,
                "caseAlsoEvaluatesReceiverOnce" to ::caseAlsoEvaluatesReceiverOnce,
                "caseWith" to ::caseWith,
                "caseRun" to ::caseRun,
                "caseRunBlock" to ::caseRunBlock,
                "caseLet" to ::caseLet,
                "caseLetNamedParam" to ::caseLetNamedParam,
                "caseTakeIf" to ::caseTakeIf,
                "caseTakeUnless" to ::caseTakeUnless,
                "caseTakeIfChained" to ::caseTakeIfChained,
                "caseNestedReceivers" to ::caseNestedReceivers,
                "caseCustomReceiverLambda" to ::caseCustomReceiverLambda,
                "caseReceiverCapturesOuter" to ::caseReceiverCapturesOuter,
                "caseGenericReceiverLambda" to ::caseGenericReceiverLambda,
                "caseApplyReturnsReceiver" to ::caseApplyReturnsReceiver,
                "caseLetNullSafe" to ::caseLetNullSafe,
                "caseWithNestedApply" to ::caseWithNestedApply,
                "caseScopeInsideLambda" to ::caseScopeInsideLambda,
            ),
        )
        topic(
            "ProbeMisc.kt",
            listOf(
                "caseNullInStringTemplate" to ::caseNullInStringTemplate,
                "caseNullToString" to ::caseNullToString,
                "caseSafeCallLetReturningFalse" to ::caseSafeCallLetReturningFalse,
                "caseSafeCallLetReturningTrue" to ::caseSafeCallLetReturningTrue,
                "caseSafeCallLetReturningZero" to ::caseSafeCallLetReturningZero,
                "caseSafeCallRunReturningFalse" to ::caseSafeCallRunReturningFalse,
                "caseTakeIfElvisFalse" to ::caseTakeIfElvisFalse,
            ),
        )
        topic(
            "ProbeFollowup.kt",
            listOf(
                "caseAddTrailingLambdaNoLoop" to ::caseAddTrailingLambdaNoLoop,
                "caseAddParenthesisedLambda" to ::caseAddParenthesisedLambda,
                "caseAddNonLambdaValue" to ::caseAddNonLambdaValue,
                "caseExtPropOnString" to ::caseExtPropOnString,
                "caseCompareToDiscriminating" to ::caseCompareToDiscriminating,
                "caseLocalFnDefaultConstant" to ::caseLocalFnDefaultConstant,
                "caseLambdaInVarargListOf" to ::caseLambdaInVarargListOf,
            ),
        )
        File(outDir, "report.txt").writeText(report.toString())
    }
}
