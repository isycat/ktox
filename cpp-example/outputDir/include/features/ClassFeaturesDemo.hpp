#pragma once

#include "ktox-lib.hpp"

// package: com.example.features

namespace com {
    namespace example {
        namespace features {

            class Counter {
            public:
                int32_t count;

                int32_t increment() {
                    this.count++;
                    return this.count;
                }

                auto reset() {
                    this.count = 0;
                }

                int32_t readCount() {
                    return this.count;
                }

            };

            class Describable {
            public:
                virtual std::string describe() = 0;
                virtual ~Describable() = default;
            };

            class Product {
            public:
                std::string name;
                int32_t price;

                Product(std::string name, int32_t price) : name(name), price(price) {}

                virtual std::string describe() {
                    return "" + std::to_string(this.name) + ": " + std::to_string(this.price) + "";
                }

            };

            template <typename T>
            class Box {
            public:
                T value;

                Box(T value) : value(value) {}

                T get() {
                    return this.value;
                }

            };

            class Config {
            public:
                std::string host;
                int32_t port;

                Config(std::string host, int32_t port) : host(host), port(port) {}

            };

            int32_t demoCounter() {
                const auto c = Counter();
                c.increment();
                c.increment();
                c.increment();
                return c.readCount();
            }

            std::string demoProduct() {
                const auto p = Product("Widget", 42);
                return p.describe();
            }

            int32_t demoBox() {
                const auto intBox = Box(99);
                const auto strBox = Box("hello");
                return intBox[];
            }

            std::string demoCompanion() {
                const auto cfg = Config.default();
                const auto custom = Config.custom("example.com", 443);
                return "" + std::to_string(cfg.host) + ":" + std::to_string(cfg.port) + " / " + std::to_string(custom.host) + ":" + std::to_string(custom.port) + "";
            }

        } // namespace features
    } // namespace example
} // namespace com
