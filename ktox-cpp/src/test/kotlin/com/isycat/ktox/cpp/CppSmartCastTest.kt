package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * A SMART CAST narrows a reference in C++ too, EXECUTED under zig c++.
 *
 * `when (shape) { is Box -> shape.side }` reads a Box's member off something DECLARED a Shape. lua and JS never
 * notice; C++ read `shape->side` on the base and did not compile. Which references Kotlin narrows, and to what, is
 * the frontend's answer alone ([com.isycat.ktox.core.KtoxLoweringPass.SMART_CAST_TYPE]), so core stamps it and C++
 * renders the narrowed handle — which accesses the derived members and converts back wherever the base is wanted.
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppSmartCastTest {
    private open class Shape

    private class Box(val side: Int) : Shape()

    private fun describe(shape: Shape): String =
        when (shape) {
            is Box -> "box ${shape.side}"
            else -> "shape"
        }

    private fun widest(shapes: List<Shape>): Int {
        var widest = 0
        for (shape in shapes) {
            if (shape is Box && shape.side > widest) widest = shape.side
        }
        return widest
    }

    @Test
    fun `a when branch reads the narrowed type's member`() {
        CppExecutionHarness.assertProbe(
            """
            open class Shape
            class Box(val side: Int) : Shape()

            fun describe(shape: Shape): String =
                when (shape) {
                    is Box -> "box ${'$'}{shape.side}"
                    else -> "shape"
                }

            fun probe(): String = describe(Box(4)) + "," + describe(Shape())
            """,
            describe(Box(4)) + "," + describe(Shape()),
        )
    }

    @Test
    fun `an if condition narrows for the rest of the condition and the body`() {
        CppExecutionHarness.assertProbe(
            """
            open class Shape
            class Box(val side: Int) : Shape()

            fun widest(shapes: List<Shape>): Int {
                var widest = 0
                for (shape in shapes) {
                    if (shape is Box && shape.side > widest) widest = shape.side
                }
                return widest
            }

            fun probe(): String = "${'$'}{widest(listOf(Box(2), Shape(), Box(7), Box(3)))}"
            """,
            widest(listOf(Box(2), Shape(), Box(7), Box(3))).toString(),
        )
    }

    @Test
    fun `a narrowed reference is still the base where the base is wanted`() {
        CppExecutionHarness.assertProbe(
            """
            open class Shape
            class Box(val side: Int) : Shape()

            fun area(shape: Shape): Int = if (shape is Box) shape.side * shape.side else 0

            fun keep(shape: Shape): Shape = if (shape is Box) shape else shape

            fun probe(): String = "${'$'}{area(Box(3))},${'$'}{area(keep(Box(5)))}"
            """,
            "${area(Box(3))},${area(keep(Box(5)))}",
        )
    }

    private fun area(shape: Shape): Int = if (shape is Box) shape.side * shape.side else 0

    private fun keep(shape: Shape): Shape = if (shape is Box) shape else shape
}
