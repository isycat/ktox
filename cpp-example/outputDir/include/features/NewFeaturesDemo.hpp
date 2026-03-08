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
                return ktox::let(x, [&](auto& it) {
                return it * 2;
});
            }

            std::string demoNewAlso() {
                std::string log = "";
                const auto result = ktox::also(42, [&](auto& it) {
                log = "value=" + ktox::toString(it) + "";
});
                return "" + ktox::toString(result) + ":" + ktox::toString(log) + "";
            }

            std::string demoNewRun() {
                const auto greeting = ktox::run([&]() {
                const std::string prefix = "Hello";
                const std::string world = "World";
                return "" + ktox::toString(prefix) + ", " + ktox::toString(world) + "!";
});
                return greeting;
            }

            int32_t demoNewTakeIf() {
                const auto n = 7;
                const auto result = ktox::takeIf(n, [&](auto& it) {
                return it > 5;
}).value_or(-1);
                return result;
            }

            std::string demoDestructuring() {
                const auto pair = std::make_pair(10, "hello");
                const auto [num, str] = pair;
                return "" + ktox::toString(str) + ":" + ktox::toString(num) + "";
            }

            int32_t demoTypealias() {
                const Score score = 100;
                return transform(score);
            }

            int32_t demoFunctionType() {
                const Transformer doubled = [&](auto& it) {
                it * 2;
};
                return applyTwice(3, doubled);
            }

            std::string demoStringInterpolation() {
                const std::string name = "World";
                const auto count = 42;
                return "Hello, " + ktox::toString(name) + "! Count: " + ktox::toString(count) + "";
            }

        } // namespace features
    } // namespace example
} // namespace com
