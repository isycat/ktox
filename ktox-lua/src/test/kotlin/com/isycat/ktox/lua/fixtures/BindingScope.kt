package com.isycat.ktox.lua.fixtures

/**
 * The shape of a DSL a build evaluates itself (ktox-dota's panorama layout: `Label() bind ::title` inside `layout { }`):
 * a class on the classpath that ktox emitted nothing for, declaring an extension in its own body. Its uses are read by
 * whatever gives the DSL its meaning, and stay as they are written.
 */
class BindingScope {
    val bound = mutableListOf<String>()

    infix fun <T : Any> T.bindTo(name: String): T {
        bound += name
        return this
    }
}

fun bindings(block: BindingScope.() -> Unit): BindingScope = BindingScope().apply(block)
