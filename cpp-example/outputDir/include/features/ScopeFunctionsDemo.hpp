#pragma once

#include "ktox-lib.hpp"

// package: com.example.features

namespace com {
    namespace example {
        namespace features {

            using namespace ktox;

            int32_t demoLetTransform() {
                const std::string message = "hello world";
                const auto wordCount = ktox::let(message, [&](auto&& it) {
                return static_cast<int32_t>(it.size());
});
                return wordCount;
            }

            std::string demoLetChain() {
                const std::string trimmed = ktox::let(std::string("  hello  "), [&](auto&& it) {
                return ktox::trim(it);
});
                const std::string upper = ktox::let(trimmed, [&](auto&& it) {
                return ktox::to_upper(it);
});
                return upper;
            }

            int32_t demoAlso() {
                auto sideEffect = 0;
                auto value = 42;
                ktox::also(value, [&](auto&& it) {
                sideEffect = ktox::add32(it, 1);
});
                return ktox::add32(value, sideEffect);
            }

            int32_t demoApply() {
                auto result = 0;
                const auto n = 10;
                ktox::apply(n, [&](auto& self) {
                result = 15;
});
                return result;
            }

            int32_t demoRun() {
                const auto x = 3;
                const auto y = 4;
                return ktox::run([&]() {
                return ktox::add32(ktox::mul32(x, x), ktox::mul32(y, y));
});
            }

            bool demoTakeIf() {
                const auto n = 5;
                const auto positive = ktox::takeIf(n, [&](auto&& it) {
                return it > 0;
});
                return positive != std::nullopt;
            }

            int32_t demoRepeat() {
                auto count = 0;
                ktox::repeat(5, [&](int32_t it) {
                ktox::postInc32(count);
});
                return count;
            }

        } // namespace features
    } // namespace example
} // namespace com
