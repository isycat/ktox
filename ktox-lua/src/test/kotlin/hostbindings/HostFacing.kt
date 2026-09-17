package hostbindings

import com.isycat.ktox.annotations.NativeName

/**
 * A binding a CONSUMER declares for its host, in its own package — the shape ktox's own `com.isycat.ktox.` packages
 * hide, since every import of those is skipped by prefix. The host declares the type and the constants; nothing ktox
 * emits does, so nothing it emits can load them either.
 */
@NativeName("HostFacing_t")
enum class HostFacing(
    val value: Int,
) {
    @NativeName("HOST_FACING_NORTH")
    NORTH(0),

    @NativeName("HOST_FACING_SOUTH")
    SOUTH(1),
}
