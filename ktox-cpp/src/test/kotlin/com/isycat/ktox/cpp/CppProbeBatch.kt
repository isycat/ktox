package com.isycat.ktox.cpp

import org.junit.Ignore
import org.junit.Test
import org.junit.runner.notification.RunNotifier
import org.junit.runners.BlockJUnit4ClassRunner

/**
 * Runs a pin class's probes as ONE program. Before the tests run, every test method is invoked once in COLLECT mode,
 * where [CppExecutionHarness.assertProbe] records its probe and asserts nothing; the probes are transpiled by one
 * transpiler, compiled into one executable in packages of their own, run once, and their answers kept
 * ([CppExecutionHarness.answerBatch]). The tests then run as they always did: assertProbe passes from the batch where
 * the batch answered what the test expects, and compiles the probe alone everywhere else - a batch that does not
 * compile, a probe the collect pass did not reach, an answer that differs (the alone compile's log and emission are
 * what a failure needs). 511 probes compiled one executable each were 27 of the full suite's 30 minutes.
 */
class CppProbeBatch(klass: Class<*>) : BlockJUnit4ClassRunner(klass) {
    override fun run(notifier: RunNotifier) {
        val probes =
            CppExecutionHarness.collect {
                for (method in testClass.getAnnotatedMethods(Test::class.java)) {
                    if (method.getAnnotation(Ignore::class.java) != null) continue
                    try {
                        method.invokeExplosively(testClass.onlyConstructor.newInstance())
                    } catch (_: Throwable) {
                        // A method asserting on something other than its probe fails here and runs for real below.
                    }
                }
            }
        CppExecutionHarness.answerBatch(testClass.name, probes)
        super.run(notifier)
    }
}
