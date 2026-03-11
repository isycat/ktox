# Language Guide: Advanced Features

This section covers advanced Kotlin language features and their C++ transpilation.

### Generics

`ktox-cpp` transpiles Kotlin generics to C++ templates.

**Kotlin:**
```kotlin
class Box<T>(val value: T)

fun <T> identity(item: T): T = item
```

**C++:**
```cpp
template <typename T>
class Box {
public:
    T value;
    Box(T value) : value(value) {}
};

template <typename T>
T identity(T item) {
    return item;
}
```

### Lambdas & Higher-Order Functions

Kotlin lambdas are transpiled to C++ lambdas with a capture-all by reference (`[&]`).

**Kotlin:**
```kotlin
val multiply = { x: Int, y: Int -> x * y }

fun <T> T.let(block: (T) -> Unit) {
    block(this)
}
```

**C++:**
```cpp
const auto multiply = [&](auto x, auto y) {
    return x * y;
};

template <typename T, typename F>
void let(T self, F block) {
    block(self);
}
```

### Collections & Standard Library

`ktox-cpp` provides a runtime library (`ktox-lib.hpp`) that maps Kotlin's standard library functions to C++ using `std::vector` and `std::unordered_map`.

**Kotlin:**
```kotlin
val list = listOf(1, 2, 3)
val doubled = list.map { it * 2 }
val evens = list.filter { it % 2 == 0 }
```

**C++:**
```cpp
const auto list = std::vector<int32_t>{1, 2, 3};
const auto doubled = ktox::map(list, [&](auto it) { return it * 2; });
const auto evens = ktox::filter(list, [&](auto it) { return it % 2 == 0; });
```

### Exception Handling

Kotlin's `try-catch` blocks map directly to C++, with `Exception` mapped to `std::exception`.

**Kotlin:**
```kotlin
try {
    performAction()
} catch (e: Exception) {
    println("Error: ${e.message}")
}
```

**C++:**
```cpp
try {
    performAction();
} catch (const std::exception& e) {
    println("Error: " + ktox::toString(e.what()));
}
```

### Annotations

Annotations can be used to control the transpilation process.

**Kotlin:**
```kotlin
@NativeName("external_func")
fun myFunc() { }
```

**C++:**
```cpp
// Emitted as:
void external_func() { }
```
