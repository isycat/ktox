#pragma once

#include "ktox-lib.hpp"

// package: com.example.features

namespace com {
    namespace example {
        namespace features {

            std::string demoAlso() {
                auto n = 7;
                std::string log = "";
                ktox::also(n, [&](auto x) {
                    return log = "x=" + ktox::toString(x) + "";
});
                return log;
            }

            std::string demoRun() {
                return ktox::run([&]() {
                    std::string label = "scope";
                    return "run: " + ktox::toString(label) + "";
});
            }

            int32_t demoTakeIf() {
                auto positive = 5;
                return ktox::takeIf(positive, [&](auto n) {
                    return n > 0;
}).value_or(-1);
            }

        } // namespace features
    } // namespace example
} // namespace com
