#pragma once

#include "ktox-lib.hpp"

// package: com.example.features

namespace com {
    namespace example {
        namespace features {

            using namespace ktox;

            int32_t demoControlFlow() {
                auto sum = 0;
                for (auto i = 1; i <= 5; i += 1) {
                    sum += i;
                }
                auto x = 10;
                while (x > 5) {
                    x = x - 1;
                }
                const auto result = (sum == 15 ? [&]() {
                return sum + x;
}() : [&]() {
                return 0;
}());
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
                const std::string lang = "C++";
                const auto version = 17;
                return "Running on " + ktox::toString(lang) + " " + ktox::toString(version + 3) + "";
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
