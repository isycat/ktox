#pragma once

#include "ktox-lib.hpp"

// package: com.example.features

namespace com {
    namespace example {
        namespace features {

            using namespace ktox;

            class Animal {
            public:
                std::string name;

                Animal(std::string name) : name(name) {}

                virtual std::string describe() {
                    return "Animal: " + ktox::toString(name) + "";
                }

                virtual std::string sound() {
                    return "...";
                }

                virtual ~Animal() = default;

            };

            class Dog : public Animal {
            public:

                Dog(std::string name) : Animal(name) {}

                virtual std::string sound() {
                    return "Woof!";
                }

                std::string bark() {
                    return "" + ktox::toString(name) + " says: " + ktox::toString(sound()) + "";
                }

            };

            class Cat : public Animal {
            public:

                Cat(std::string name) : Animal(name) {}

                virtual std::string sound() {
                    return "Meow!";
                }

            };

            std::string demoInheritance() {
                auto dog = Dog("Rex");
                auto cat = Cat("Luna");
                return "" + ktox::toString(dog.bark()) + ", " + ktox::toString(cat.describe()) + "";
            }

        } // namespace features
    } // namespace example
} // namespace com
