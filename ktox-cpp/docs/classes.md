# Language Guide: Classes & Objects

This section covers how Kotlin classes, interfaces, and objects are transpiled to C++.

### The reference model

Kotlin objects are **references**: assigning or passing an object shares the one instance, and
`===` compares identity. C++ values are copies. `ktox-cpp` closes that gap by emitting values of
user-class type as `std::shared_ptr<T>`:

- `Dog()` constructs on the heap: `std::make_shared<Dog>()`.
- Member access on a reference is `->`; mutation through a parameter is visible to the caller.
- A base-typed value (`val a: Animal = Dog()`) never slices — virtual dispatch answers the
  override, exactly as Kotlin does.
- `val` maps to a `const std::shared_ptr<T>`: the *reference* is constant, the object stays
  mutable — Kotlin's `val` exactly.
- A nullable reference `T?` maps to `std::optional<std::shared_ptr<T>>`, so all of the nullable
  machinery (`?.`, `?:`, `!!`) works unchanged.
- `===`/`!==` compare the pointers. `==`/`!=` lower to `ktox::eq`/`ktox::neq`, which are
  null-safe and call a declared `equals` member when the class has one, falling back to
  identity (Kotlin's `Any.equals`) otherwise.
- `is` / `as` / `as?` lower to `ktox::isInstance` / `ktox::cast` / `ktox::safeCast`
  (`dynamic_pointer_cast` underneath; `as` throws like Kotlin's `ClassCastException`).

Every ROOT class (one with no superclass) derives `ktox::KtObject`, which carries
`enable_shared_from_this` (so `this` used as a *value* rejoins the `shared_ptr` family) and a
virtual `toString()` whose default is Kotlin's `Any.toString` shape — a `toString` override
dispatches through base-typed references, including in string templates.

Not every declaration is a reference. The carve-outs, each keeping its value representation:

| Kind                    | Representation                                          |
| ----------------------- | ------------------------------------------------------- |
| `data class`            | value (structural `operator==`, `toString`, `copy()`)   |
| pure-data `interface`   | aggregate struct (designated-initialiser construction)  |
| `enum class`            | C++ `enum class`                                        |
| class-level `@NativeName` | externally owned native type, never wrapped           |
| exception family        | value — C++ throws by value, catches by reference       |
| `object` singleton      | `Foo::instance()` reference                             |

Only a *positively classified* user class changes emission: an unresolved type keeps the value
shapes, and any mismatch fails the C++ compile loudly rather than emitting silently wrong code.

### Classes

Kotlin classes are transpiled to C++ `class` declarations. Primary constructor parameters with `val` or `var` become public fields.

**Kotlin:**
```kotlin
class Person(val name: String, var age: Int) {
    fun greet() {
        println("Hello, $name")
    }
}

fun birthday(p: Person) {
    p.age = p.age + 1   // visible to the caller: p is a reference
}
```

**C++:**
```cpp
class Person : public ktox::KtObject {
public:
    std::string name;
    int32_t age;

    Person(std::string name, int32_t age) : name(name), age(age) {}

    void greet() {
        // println helper from ktox-lib.hpp
        println("Hello, " + ktox::toString(name) + "");
    }
};

auto birthday(std::shared_ptr<Person> p) {
    p->age = p->age + 1;
}

// Construction:
const auto p = std::make_shared<Person>("Ada", 36);
```

### Inheritance & Interfaces

`ktox-cpp` supports single inheritance and multiple interfaces, mapping them to C++ `public`
inheritance. Because values are references, a derived instance passed as its base type never
slices and virtual dispatch works everywhere.

**Kotlin:**
```kotlin
interface Drawable {
    fun draw()
}

open class Shape(val color: String)

class Circle(color: String, val radius: Double) : Shape(color), Drawable {
    override fun draw() {
        println("Drawing a $color circle")
    }
}
```

**C++:**
```cpp
class Drawable {
public:
    virtual void draw() = 0;
    virtual ~Drawable() = default;
};

class Shape : public ktox::KtObject {
public:
    std::string color;
    Shape(std::string color) : color(color) {}
    virtual ~Shape() = default;
};

class Circle : public Shape, public Drawable {
public:
    double radius;

    Circle(std::string color, double radius)
        : Shape(color), radius(radius) {}

    void draw() override {
        println("Drawing a " + ktox::toString(color) + " circle");
    }
};

// No slicing, ever:
std::shared_ptr<Shape> s = std::make_shared<Circle>("red", 2.0);
```

### Objects and Companion Objects

Kotlin `object` declarations and `companion object`s are transpiled to C++ classes with static members or as singletons.

#### Companion Objects

Companion objects are transpiled to `static` members within the containing C++ class. Calls use the scope resolution operator `::`.

**Kotlin:**
```kotlin
class Config(val host: String) {
    companion object {
        val DEFAULT_PORT = 8080
        fun createDefault() = Config("localhost")
    }
}
```

**C++:**
```cpp
class Config : public ktox::KtObject {
public:
    std::string host;
    Config(std::string host) : host(host) {}

    static constexpr auto DEFAULT_PORT = 8080;
    static std::shared_ptr<Config> createDefault() {
        return std::make_shared<Config>("localhost");
    }
};

// Usage:
const auto cfg = Config::createDefault();
```

#### Object Declarations

Kotlin `object` declarations are transpiled to Meyer's singletons in C++.

**Kotlin:**
```kotlin
object Database {
    val name = "Production"
    fun connect() { /* ... */ }
}
```

**C++:**
```cpp
class Database {
public:
    static Database& instance() {
        static Database inst;
        return inst;
    }

    std::string name = "Production";
    void connect() { /* ... */ }

private:
    Database() = default;
};
```

### Data Classes

`data class` declarations generate standard C++ boilerplate like `operator==` and `toString()`.
Data classes are (for now — see `docs/known-limitations.md`) VALUE types: they construct on the
stack and copy on assignment, which matches their structural-equality, `copy()`-centric usage.

**Kotlin:**
```kotlin
data class Point(val x: Int, val y: Int)
```

**C++:**
```cpp
class Point {
public:
    int32_t x;
    int32_t y;

    Point(int32_t x, int32_t y) : x(x), y(y) {}

    bool operator==(const Point& other) const {
        return x == other.x && y == other.y;
    }

    std::string toString() const {
        return "Point(x=" + ktox::toString(x) + ", y=" + ktox::toString(y) + ")";
    }
};
```

### Operator Overloading

Kotlin `operator` functions on reference-model classes emit free C++ operators that forward
through the reference. `equals` and `compareTo` emit **no** free operators — a free `==`/`<` on
`shared_ptr` operands would shadow reference identity/ordering — and route through `ktox::eq` and
the `ktox::lt` family at use sites instead. `get`/`set` subscripts render as `->get(k)` /
`->set(k, v)` calls at every use site (C++ before 23 has no free `operator[]`).

**Kotlin:**
```kotlin
class Vec2(val x: Float, val y: Float) {
    operator fun plus(other: Vec2) = Vec2(x + other.x, y + other.y)
}
```

**C++:**
```cpp
class Vec2 : public ktox::KtObject {
public:
    float x;
    float y;

    Vec2(float x, float y) : x(x), y(y) {}

    std::shared_ptr<Vec2> plus(std::shared_ptr<Vec2> other) {
        return std::make_shared<Vec2>(x + other->x, y + other->y);
    }
};

inline std::shared_ptr<Vec2> operator+(const std::shared_ptr<Vec2>& a, std::shared_ptr<Vec2> b) {
    return a->plus(b);
}
```
