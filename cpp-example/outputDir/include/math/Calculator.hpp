#pragma once

#include "ktox-lib.hpp"

// package: com.example.math

namespace com {
    namespace example {
        namespace math {

            using namespace ktox;

            class Calculator : public ktox::KtObject {
            public:

                int32_t add(int32_t a, int32_t b) {
                    return ktox::add32(a, b);
                }

                int32_t multiply(int32_t a, int32_t b) {
                    return ktox::mul32(a, b);
                }

                double divide(double a, double b) {
                    return a / b;
                }

                bool isPositive(int32_t n) {
                    return n > 0;
                }

                std::string toString() override { return "com.example.math.Calculator"; }

            };

        } // namespace math
    } // namespace example
} // namespace com
