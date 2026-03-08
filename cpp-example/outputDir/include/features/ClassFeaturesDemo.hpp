#pragma once

#include "ktox-lib.hpp"

// package: com.example.features

namespace com {
    namespace example {
        namespace features {

            using namespace ktox;

            class Counter {
            public:
                int32_t count;

                int32_t increment() {
                    count++;
                    return count;
                }

                auto reset() {
                    count = 0;
                }

                int32_t readCount() {
                    return count;
                }

            };

            class Describable {
            public:
                virtual std::string describe() = 0;
                virtual ~Describable() = default;
            };

            class Product : public Describable {
            public:
                std::string name;
                int32_t price;

                Product(std::string name, int32_t price) : name(name), price(price) {}

                virtual std::string describe() {
                    return "" + ktox::toString(name) + ": " + ktox::toString(price) + "";
                }

            };

            template <typename T>
            class Box {
            public:
                T value;

                Box(T value) : value(value) {}

                T get() {
                    return value;
                }

            };

            class Config {
            public:
                std::string host;
                int32_t port;

                Config(std::string host, int32_t port) : host(host), port(port) {}

                static constexpr auto DEFAULT_PORT = 8080;

                static Config defaultConfig() {
                    return Config("localhost", 8080);
                }

                static Config custom(std::string host, int32_t port) {
                    return Config(host, port);
                }

            };

            int32_t demoCounter() {
                auto c = Counter();
                c.increment();
                c.increment();
                c.increment();
                return c.readCount();
            }

            std::string demoProduct() {
                auto p = Product("Widget", 42);
                return p.describe();
            }

            int32_t demoBox() {
                auto intBox = Box(99);
                const auto strBox = Box("hello");
                return intBox.get();
            }

            std::string demoCompanion() {
                const auto cfg = Config::defaultConfig();
                const auto custom = Config::custom("example.com", 443);
                return "" + ktox::toString(cfg.host) + ":" + ktox::toString(cfg.port) + " / " + ktox::toString(custom.host) + ":" + ktox::toString(custom.port) + "";
            }

        } // namespace features
    } // namespace example
} // namespace com
