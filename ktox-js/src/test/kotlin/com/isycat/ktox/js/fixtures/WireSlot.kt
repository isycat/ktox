package com.isycat.ktox.js.fixtures

/**
 * pocket2 shared-module shape (#247): a WIRE class consumed from a JAR, together with an extension
 * property declared on it in the same jar. This is the side of #247 that no source-only test can
 * reach — the consumer module never sees the declaration's PSI, only the compiled `WireSlotKt`
 * facade, and it has to compose the same free-getter name the declaring module emitted. pocket2's
 * panorama module reads `val ShopItem.asOffer` exactly this way (`import …shared.asOffer`), which is
 * where the bare-field-read miscompile was found.
 */
open class WireSlot(
    var enabled: Boolean,
)

val WireSlot.slotOffer: String?
    get() = if (enabled) "on" else null
