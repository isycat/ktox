#pragma once

#include "ktox-lib.hpp"

// package: com.example.features

namespace com {
    namespace example {
        namespace features {

            struct Animal {
                std::string name;

                Animal(std::string name) : name(name) {}

                std::string describe() {
                    return "Animal: " + std::to_string(this.name) + "";
                }

                std::string sound() {
                    return "...";
                }

            };

            struct Dog : public Animal {
                std::string name;

                Dog(std::string name) : name(name) {}

                std::string sound() {
                    return "Woof!";
                }

                std::string bark() {
                    return "" + std::to_string(this.name) + " says: " + std::to_string(this.sound()) + "";
                }

            };

            struct Cat : public Animal {
                std::string name;

                Cat(std::string name) : name(name) {}

                std::string sound() {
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
