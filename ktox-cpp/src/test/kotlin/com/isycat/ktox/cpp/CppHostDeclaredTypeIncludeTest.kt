package com.isycat.ktox.cpp

import hostbindings.HostFacing
import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * A type the HOST declares has no header of ours to include, EXECUTED under zig c++.
 *
 * An import becomes an `#include` of the header that declares the type, and a `@NativeName` binding is declared by
 * nothing ktox emits: the include named a file no build produces, so the whole translation unit failed to compile -
 * every use of the binding in it already correct. ktox's own bindings hid this behind the package prefixes the
 * include filter skips; a consumer declares its bindings in its own package ([HostFacing]), where nothing skipped them.
 */
@RunWith(CppProbeBatch::class)
class CppHostDeclaredTypeIncludeTest {
    /** What the host declares: the type and a constant per entry, as its own header would. */
    private val hostHeader =
        """
        #include <cstdint>
        using HostFacing_t = int32_t;
        constexpr int32_t HOST_FACING_NORTH = 0;
        constexpr int32_t HOST_FACING_SOUTH = 1;
        """

    @Test
    fun `a file importing a host-declared type compiles, and the binding reads the host's value`() {
        CppExecutionHarness.assertProbe(
            """
            import hostbindings.HostFacing

            fun probe(): String {
                val facing = HostFacing.SOUTH
                return if (facing == HostFacing.NORTH) "north" else "not north"
            }
            """,
            if (HostFacing.SOUTH == HostFacing.NORTH) "north" else "not north",
            prelude = hostHeader,
        )
    }
}
