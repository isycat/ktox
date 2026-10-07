#pragma once

#include "ktox-lib.hpp"

// package: com.example.features

namespace com {
    namespace example {
        namespace features {

            using namespace ktox;

            class Counter : public ktox::KtObject {
            public:
                int32_t count = 0;

                int32_t increment() {
                    ktox::postInc32(count);
                    return count;
                }

                auto reset() {
                    count = 0;
                }

                int32_t readCount() {
                    return count;
                }

                std::string toString() override { return "com.example.features.Counter"; }

            };

            class Describable : public virtual ktox::KtRoot {
            public:
                virtual std::string describe() = 0;
                virtual ~Describable() = default;
            };

            class Product : public virtual Describable, public ktox::KtObject {
            public:
                std::string name;
                int32_t price;

                Product(std::string name, int32_t price) : name(name), price(price) {}

                virtual std::string describe() {
                    return "" + ktox::toString(name) + ": " + ktox::toString(price) + "";
                }

                std::string toString() override { return "com.example.features.Product"; }

            };

            template <typename T>
            class Box : public ktox::KtObject {
            public:
                T value;

                Box(T value) : value(value) {}

                T get() {
                    return value;
                }

                std::string toString() override { return "com.example.features.Box"; }

            };

            class Config : public ktox::KtObject {
            public:
                std::string host;
                int32_t port;

                Config(std::string host, int32_t port) : host(host), port(port) {}

                static constexpr auto DEFAULT_PORT = 8080;

                static std::shared_ptr<Config> defaultConfig() {
                    return std::make_shared<Config>("localhost", 8080);
                }

                static std::shared_ptr<Config> custom(std::string host, int32_t port) {
                    return std::make_shared<Config>(host, port);
                }

                std::string toString() override { return "com.example.features.Config"; }

            };

            int32_t demoCounter() {
                auto c = std::make_shared<Counter>();
                c->increment();
                c->increment();
                c->increment();
                return c->readCount();
            }

            std::string demoProduct() {
                auto p = std::make_shared<Product>("Widget", 42);
                return p->describe();
            }

            int32_t demoBox() {
                auto intBox = std::make_shared<Box<int32_t>>(99);
                const auto strBox = std::make_shared<Box<std::string>>("hello");
                return intBox->get();
            }

            std::string demoCompanion() {
                const auto cfg = Config::defaultConfig();
                const auto custom = Config::custom("example.com", 443);
                return "" + ktox::toString(cfg->host) + ":" + ktox::toString(cfg->port) + " / " + ktox::toString(custom->host) + ":" + ktox::toString(custom->port) + "";
            }

        } // namespace features
    } // namespace example
} // namespace com
