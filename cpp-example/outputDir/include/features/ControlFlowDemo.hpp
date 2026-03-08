#pragma once

#include "ktox-lib.hpp"

// package: com.example.features

namespace com {
    namespace example {
        namespace features {

            int32_t demoControlFlow() {
                auto sum = 0;
                for (auto i = 1; i <= 5; i += 1) {
                    sum += i;
                }
                auto x = 10;
                while (x > 5) {
                    x = x - 1;
                }
                auto result = (sum == 15 ? sum + x : 0);
                return result;
            }

            int32_t demoRanges() {
                auto total = 0;
                for (auto i = 0; i < 5; i += 1) {
                    total += i;
                }
                for (auto i = 5; i >= 1; i -= 1) {
                    total += i;
                }
                return total;
            }

            std::string demoStringTemplate() {
                std::string lang = "C++";
                auto version = 17;
                return "Running on " + ktox::toString(lang) + " " + ktox::toString(version + 3) + "";
            }

            int32_t demoDoWhile() {
                auto n = 0;
                do {
                    n++;
                }while (n < 5);
                return n;
            }

            int32_t demoImplicitReturn() {
                auto blockResult = ktox::run([&]() {
                    auto a = 3;
                    auto b = 4;
                    return a + b;
});
                auto letResult = ktox::let(blockResult, [&](auto n) {
                    auto doubled = n * 2;
                    return doubled + 1;
});
                return letResult;
            }

        } // namespace features
    } // namespace example
} // namespace com
