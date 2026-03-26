package com.example.features

/**
 * Demonstrates class definitions, constructor property fields, and class
 * inheritance.  In C++ these become structs with public inheritance.
 *
 * `demoInheritance()` is a function accessible from Main.hpp after
 * `#include "features/Animal.hpp"`.
 */
open class Animal(
    val name: String,
) {
    fun describe(): String = "Animal: $name"

    open fun sound(): String = "..."
}

class Dog(
    name: String,
) : Animal(name) {
    override fun sound(): String = "Woof!"

    fun bark(): String = "$name says: ${sound()}"
}

class Cat(
    name: String,
) : Animal(name) {
    override fun sound(): String = "Meow!"
}

fun demoInheritance(): String {
    var dog = Dog("Rex")
    var cat = Cat("Luna")
    return "${dog.bark()}, ${cat.describe()}"
}
