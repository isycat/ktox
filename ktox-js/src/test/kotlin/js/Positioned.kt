package js

import com.isycat.ktox.annotations.NativeName

/**
 * Compiled test-classpath fixture for the "getX(arg) is not a property getter" guard.
 *
 * `position` is a plain `var` (JVM accessors `getPosition()` / `setPosition(String)`), while
 * `getPosition(Boolean)` is an ordinary one-arg method that merely shares the stem and carries a
 * `@NativeName`. A property read/write of `position` must NEVER borrow that method's native name —
 * it is not an accessor (wrong arity). Mirrors the real panorama `PanelStyle.position` vs
 * `Panel.getPosition(Boolean)` collision that made `style.position = x` emit `style.GetPosition = x`.
 */
class Positioned {
    var position: String? = null

    @NativeName("GetPosition")
    fun getPosition(includeMargins: Boolean): Int = if (includeMargins) 1 else 0
}
