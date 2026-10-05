package com.isycat.ktox.runtime

// Kotlin's `Iterable { }`, as the standard library writes it, for every target ktox transpiles to: ktox binds a
// program's call here as it binds its sequences (KtoxSequences.kt). The standard library's is an inline function no
// target has a definition of; a target read the call as the construction of the interface it is named for.
fun <T> Iterable(iterator: () -> Iterator<T>): Iterable<T> = KtoxIteratorFactoryIterable(iterator)

class KtoxIteratorFactoryIterable<T>(
    private val factory: () -> Iterator<T>,
) : Iterable<T> {
    override fun iterator(): Iterator<T> = factory()
}
