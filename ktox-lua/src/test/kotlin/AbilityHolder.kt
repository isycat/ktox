/**
 * Test fixture: a classpath type whose method returns another @NativeName-bearing type ([BaseNPC]).
 * Mirrors dota's `BaseNPC.getAbilityByIndex(i): BaseAbility?`, so a `.mapNotNull { h.getAbilityByIndex(it) }`
 * chain has a resolvable element type for the trailing lambda's implicit `it`.
 */
interface AbilityHolder {
    val abilityCount: Int

    fun getAbilityByIndex(index: Int): BaseNPC?
}
