#pragma once

#include "ktox-lib.hpp"

// package: com.example.features

namespace com {
    namespace example {
        namespace features {

            using namespace ktox;

            std::string demoThrowAndCatch() {
                try {
                    throw std::runtime_error("something went wrong");
                }
                catch (std::runtime_error& e) {
                    return "caught";
                }
                return "no exception";
            }

            std::string demoCatchWithMessage() {
                try {
                    throw std::runtime_error("test error");
                }
                catch (std::exception& e) {
                    return "error";
                }
                return "no exception";
            }

            std::string demoExceptionMessage() {
                try {
                    throw std::invalid_argument("bad input");
                }
                catch (std::invalid_argument& e) {
                    const auto msg = e.what();
                    return "caught: " + ktox::toString(msg) + "";
                }
                return "no exception";
            }

            int32_t demoNestedTryCatch() {
                auto result = 0;
                try {
                    result += 1;
                    try {
                        result += 2;
                    }
                    catch (std::exception& e) {
                        result += 10;
                    }
                    result += 4;
                }
                catch (std::exception& e) {
                    result += 100;
                }
                return result;
            }

            int32_t demoSafeDivide(int32_t a, int32_t b) {
                if (b == 0) {
                    return -1;
                }
                return a / b;
            }

            std::string demoMultipleCatches() {
                try {
                    throw std::invalid_argument("bad arg");
                }
                catch (std::invalid_argument& e) {
                    return "illegal";
                }
                catch (std::exception& e) {
                    return "other";
                }
                return "none";
            }

            int32_t demoTryFinally() {
                auto result = 0;
                {
                    auto __ktox_finally = ktox::ScopeGuard([&] {
                        result += 10;
                    });
                    result = 1;
                }
                return result;
            }

            std::string demoTryCatchFinally() {
                std::string status = "start";
                {
                    auto __ktox_finally = ktox::ScopeGuard([&] {
                        status += "-done";
                    });
                    try {
                        status = "try";
                        throw std::runtime_error("oops");
                    }
                    catch (std::runtime_error& e) {
                        status = "caught";
                    }
                }
                return status;
            }

        } // namespace features
    } // namespace example
} // namespace com
