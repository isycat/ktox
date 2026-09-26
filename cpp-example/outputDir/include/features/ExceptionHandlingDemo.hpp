#pragma once

#include "ktox-lib.hpp"

// package: com.example.features

namespace com {
    namespace example {
        namespace features {

            using namespace ktox;

            std::string demoThrowAndCatch() {
                try {
                    throw ktox::RuntimeException("something went wrong");
                }
                catch (ktox::RuntimeException& e) {
                    return "caught";
                }
                return "no exception";
            }

            std::string demoCatchWithMessage() {
                try {
                    throw ktox::RuntimeException("test error");
                }
                catch (ktox::Exception& e) {
                    return "error";
                }
                return "no exception";
            }

            std::string demoExceptionMessage() {
                try {
                    throw ktox::IllegalArgumentException("bad input");
                }
                catch (ktox::IllegalArgumentException& e) {
                    const auto msg = e.message();
                    return "caught: " + ktox::toString(msg) + "";
                }
                return "no exception";
            }

            int32_t demoNestedTryCatch() {
                auto result = 0;
                try {
                    ktox::addAssign32(result, 1);
                    try {
                        ktox::addAssign32(result, 2);
                    }
                    catch (ktox::Exception& e) {
                        ktox::addAssign32(result, 10);
                    }
                    ktox::addAssign32(result, 4);
                }
                catch (ktox::Exception& e) {
                    ktox::addAssign32(result, 100);
                }
                return result;
            }

            int32_t demoSafeDivide(int32_t a, int32_t b) {
                if (b == 0) {
                    return -1;
                }
                return ktox::div32(a, b);
            }

            std::string demoMultipleCatches() {
                try {
                    throw ktox::IllegalArgumentException("bad arg");
                }
                catch (ktox::IllegalArgumentException& e) {
                    return "illegal";
                }
                catch (ktox::Exception& e) {
                    return "other";
                }
                return "none";
            }

            int32_t demoTryFinally() {
                auto result = 0;
                {
                    auto __ktox_finally = ktox::ScopeGuard([&] {
                        ktox::addAssign32(result, 10);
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
                        throw ktox::RuntimeException("oops");
                    }
                    catch (ktox::RuntimeException& e) {
                        status = "caught";
                    }
                }
                return status;
            }

        } // namespace features
    } // namespace example
} // namespace com
