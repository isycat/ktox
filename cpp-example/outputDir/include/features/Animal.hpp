#pragma once

#include "ktox-lib.hpp"

// package: com.example.features

namespace com {
    namespace example {
        namespace features {

            using namespace ktox;

            class Animal : public ktox::KtObject {
            public:
                std::string name;

                Animal(std::string name) : name(name) {}

                virtual std::string describe() {
                    return "Animal: " + ktox::toString(name) + "";
                }

                virtual std::string sound() {
                    return "...";
                }

                std::string toString() override { return "com.example.features.Animal"; }

                virtual ~Animal() = default;

            };

            class Dog : public Animal {
            public:

                Dog(std::string name) : Animal(name) {}

                virtual std::string sound() {
                    return "Woof!";
                }

                std::string bark() {
                    return ktox::concat({ktox::toString(name), " says: ", ktox::toString(sound())});
                }

                std::string toString() override { return "com.example.features.Dog"; }

            };

            class Cat : public Animal {
            public:

                Cat(std::string name) : Animal(name) {}

                virtual std::string sound() {
                    return "Meow!";
                }

                std::string toString() override { return "com.example.features.Cat"; }

            };

            std::string demoInheritance() {
                auto dog = std::make_shared<Dog>("Rex");
                auto cat = std::make_shared<Cat>("Luna");
                return ktox::concat({ktox::toString(dog->bark()), ", ", ktox::toString(cat->describe())});
            }

        } // namespace features
    } // namespace example
} // namespace com
