#pragma once

#include "ktox-lib.hpp"

// package: com.example.features

namespace com {
    namespace example {
        namespace features {

            class Animal {
            public:
                std::string name;

                Animal(std::string name) : name(name) {}

                virtual std::string describe() {
                    return "Animal: " + std::to_string(this.name) + "";
                }

                virtual std::string sound() {
                    return "...";
                }

                virtual ~Animal() = default;

            };

            class Dog : public Animal {
            public:
                std::string name;

                Dog(std::string name) : name(name) {}

                virtual std::string sound() {
                    return "Woof!";
                }

                std::string bark() {
                    return "" + std::to_string(this.name) + " says: " + std::to_string(this.sound()) + "";
                }

            };

            class Cat : public Animal {
            public:
                std::string name;

                Cat(std::string name) : name(name) {}

                virtual std::string sound() {
                    return "Meow!";
                }

            };

            std::string demoInheritance() {
                const auto dog = Dog("Rex");
                const auto cat = Cat("Luna");
                return "" + std::to_string(dog.bark()) + ", " + std::to_string(cat.describe()) + "";
            }

        } // namespace features
    } // namespace example
} // namespace com
