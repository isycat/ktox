#pragma once

#include "ktox-lib.hpp"

// package: com.example.features

namespace com {
    namespace example {
        namespace features {

            int32_t demoControlFlow() {
                auto sum = 0;
                for (auto& i : ktox::range(1, 5)) {
                    sum += i;
                }
                auto x = 10;
                while (x > 5) {
                    x = x - 1;
                }
                sum + x;
                const auto result = (sum == 15 ? [&]() {
}() : 0);
                return result;
            }

            int32_t demoRanges() {
                auto total = 0;
                for (auto& i : 0 until 5) {
                    total += i;
                }
                for (auto& i : 5 downTo 1) {
                    total += i;
                }
                return total;
            }

            std::string demoStringTemplate() {
                const auto lang = "C++";
                const auto version = 17;
                return "Running on " + std::to_string(lang) + " " + std::to_string(version + 3) + "";
            }

            int32_t demoDoWhile() {
                auto n = 0;
                do {
                    n++;
                }while (n < 5);
                return n;
            }

        } // namespace features
    } // namespace example
} // namespace com
