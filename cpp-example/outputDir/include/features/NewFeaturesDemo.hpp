#pragma once

#include "ktox-lib.hpp"

// package: com.example.features

namespace com {
    namespace example {
        namespace features {

            using namespace ktox;

            using Score = int32_t;

            using NamedScore = std::pair<std::string, int32_t>;

            using Transformer = std::function<int32_t(int32_t)>;

            int32_t transform(int32_t x, Transformer op) {
                return op(x);
            }

            int32_t applyTwice(int32_t x, Transformer op) {
                return op(op(x));
            }

            int32_t demoNewLet() {
                const auto x = 5;
                return ktox::let(x, [&](auto&& it) {
                return ktox::mul32(it, 2);
});
            }

            std::string demoNewAlso() {
                std::string log = "";
                auto x = 42;
                const auto result = ktox::also(x, [&](auto&& it) {
                log = "value=" + ktox::toString(it) + "";
});
                return "" + ktox::toString(result) + ":" + ktox::toString(log) + "";
            }

            std::string demoNewRun() {
                const std::string greeting = ktox::run([&]() {
                const std::string prefix = "Hello";
                const std::string world = "World";
                return "" + ktox::toString(prefix) + ", " + ktox::toString(world) + "!";
});
                return greeting;
            }

            int32_t demoNewTakeIf() {
                const auto n = 7;
                const auto result = ktox::takeIf(n, [&](auto&& it) {
                return it > 5;
}).value_or(-1);
                return result;
            }

            int32_t demoNewTakeUnless() {
                const auto n = 7;
                const auto result = ktox::takeUnless(n, [&](auto&& it) {
                return it > 100;
}).value_or(-1);
                return result;
            }

            std::string demoDestructuring() {
                const auto pair = std::pair<int32_t, std::string>(10, "hello");
                const auto [num, str] = pair;
                return "" + ktox::toString(str) + ":" + ktox::toString(num) + "";
            }

            int32_t demoTypealias() {
                const Score score = 100;
                return transform(score, [&](int32_t n) {
                return ktox::add32(n, 50);
});
            }

            int32_t demoFunctionType() {
                const Transformer doubled = [&](int32_t x) {
                return ktox::mul32(x, 2);
};
                return applyTwice(3, doubled);
            }

            std::string demoStringInterpolation() {
                const std::string name = "World";
                const auto count = 42;
                return "Hello, " + ktox::toString(name) + "! Count: " + ktox::toString(count) + "";
            }

            std::string demoLastOrNull() {
                const auto nums = ktox::List<int32_t>{1, 2, 3, 4, 5, 6};
                const auto lastEven = ktox::lastOrNull(nums, [&](auto&& it) {
                return ktox::rem32(it, 2) == 0;
});
                return "lastEven=" + ktox::toString(lastEven.value_or(-1)) + "";
            }

            std::string demoReversed() {
                const std::string s = "hello";
                const auto nums = ktox::List<int32_t>{1, 2, 3};
                const auto rev = ktox::reversed(nums);
                return ktox::concat({ktox::toString(ktox::reversed(s)), ":", ktox::toString(static_cast<int32_t>(rev.size()))});
            }

            std::string demoSortedWith() {
                const auto nums = ktox::List<int32_t>{3, 1, 4, 1, 5, 9, 2, 6};
                const auto desc = ktox::sortedWith(nums, [&](auto a, auto b) {
                return ktox::sub32(b, a);
});
                return "first=" + ktox::toString(ktox::first(desc)) + "";
            }

            class Printable : public virtual ktox::KtRoot {
            public:
                virtual std::string print() = 0;
                virtual ~Printable() = default;
            };

            class Serializable : public virtual ktox::KtRoot {
            public:
                virtual std::string serialize() = 0;
                virtual ~Serializable() = default;
            };

            class Document : public virtual Printable, public virtual Serializable, public ktox::KtObject {
            public:
                std::string content;

                Document(std::string content) : content(content) {}

                virtual std::string print() {
                    return content;
                }

                virtual std::string serialize() {
                    return "doc:" + ktox::toString(content) + "";
                }

                std::string toString() override { return "com.example.features.Document"; }

            };

            std::string demoMultiInterface() {
                auto d = std::make_shared<Document>("hello");
                return ktox::concat({ktox::toString(d->print()), ",", ktox::toString(d->serialize())});
            }

            class Vehicle : public ktox::KtObject {
            public:
                std::string brand;

                Vehicle(std::string brand) : brand(brand) {}

                virtual std::string describe() {
                    return "Vehicle:" + ktox::toString(brand) + "";
                }

                std::string toString() override { return "com.example.features.Vehicle"; }

                virtual ~Vehicle() = default;

            };

            class Car : public Vehicle {
            public:
                std::string model;

                Car(std::string brand, std::string model) : Vehicle(brand), model(model) {}

                virtual std::string describe() {
                    return Vehicle::describe() + ":" + ktox::toString(model) + "";
                }

                std::string toString() override { return "com.example.features.Car"; }

            };

            std::string demoCar() {
                auto c = std::make_shared<Car>("Toyota", "Corolla");
                return c->describe();
            }

            class Multiplier : public ktox::KtObject {
            public:
                int32_t factor;

                Multiplier(int32_t factor) : factor(factor) {}

                template <typename... A> auto invoke(A&&... a) -> decltype((*this)(std::forward<A>(a)...)) {
                    return (*this)(std::forward<A>(a)...);
                }
                template <typename... A> auto invoke(A&&... a) const -> decltype((*this)(std::forward<A>(a)...)) {
                    return (*this)(std::forward<A>(a)...);
                }
                int32_t operator()(int32_t x) {
                    return ktox::mul32(x, factor);
                }

                std::string toString() override { return "com.example.features.Multiplier"; }

            };

            int32_t demoInvoke() {
                auto triple = std::make_shared<Multiplier>(3);
                return (*triple)(5);
            }

            [[noreturn]] void panic(std::string msg) {
                throw ktox::RuntimeException(msg);
            }

        } // namespace features
    } // namespace example
} // namespace com
