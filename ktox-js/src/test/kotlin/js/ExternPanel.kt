package js

import com.isycat.ktox.annotations.NativeName

/**
 * #182 fixture: the panorama `Panel` shape — an OPEN CLASSPATH extern that source view types
 * EXTEND, whose members carry `@NativeName`. A bare call to such an inherited member binds
 * Kotlin's implicit `this`, the one implicit-receiver shape with no receiver expression to type,
 * so its rename can only come from this root.
 */
open class ExternPanel {
    @NativeName("AddClass")
    fun addClass(name: String) {}

    @NativeName("RemoveClass")
    fun removeClass(name: String) {}

    @NativeName("BHasClass")
    fun hasClass(name: String): Boolean = false

    @NativeName("SetHasClass")
    fun setHasClass(
        name: String,
        value: Boolean,
    ) {}

    @NativeName("SetDisableFocusOnMouseDown")
    fun setDisableFocusOnMouseDown(value: Boolean) {}

    /** Unannotated: the source name IS the engine name, so a bare call must keep it — and not fail. */
    fun sizeToChildren() {}
}
