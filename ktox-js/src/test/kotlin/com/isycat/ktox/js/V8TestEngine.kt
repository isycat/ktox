package com.isycat.ktox.js

import com.isycat.ktox.js.engine.V8Engine
import java.io.File
import java.nio.file.Files

/**
 * The V8 ktox-js's runtime tests execute emitted JS on: the build Gradle supplies to the test JVM (`ktox.v8.dir`, see
 * `gradle/ktox-v8.gradle.kts`), at the version Valve's Panorama runs. Never a node found on the machine, and never a
 * skipped test: a run without the engine fails.
 *
 * The probes were written against node, so [run] loads a prelude with the little of node they use first:
 * `process.exit`, `process.stdout.write` and `require("node:assert/strict")`.
 */
object V8TestEngine {
    /** The unpacked engine the build supplied. */
    val engineDir: File by lazy {
        File(System.getProperty("ktox.v8.dir") ?: error("ktox.v8.dir is not set: run the tests through Gradle, which supplies V8"))
    }

    /**
     * Runs [script] after the prelude, in the same global scope but as a script of its own, so a leading
     * `"use strict"` still applies to it. Answers the runner's exit code and output.
     */
    fun run(script: String): V8Engine.Result {
        val dir = Files.createTempDirectory("ktox-v8-probe").toFile()
        try {
            val preludeFile = File(dir, "prelude.js").apply { writeText(PRELUDE) }
            val scriptFile = File(dir, "probe.js").apply { writeText(script) }
            return V8Engine.run(engineDir, listOf(preludeFile.absolutePath, scriptFile.absolutePath))
        } finally {
            dir.deleteRecursively()
        }
    }

    private val PRELUDE =
        """
        // node's process and assert, as far as ktox-js's probes use them.
        var process = {
          exit: function (code) { quit(code === undefined ? 0 : code); },
          stdout: { write: function (text) { write(String(text)); } },
        };
        var require = (function () {
          function describe(value) {
            try { return JSON.stringify(value); } catch (e) { return String(value); }
          }
          function fail(message, actual, expected) {
            throw new Error((message ? message + ": " : "") + "expected " + describe(expected) + " but got " + describe(actual));
          }
          function deepEqual(a, b) {
            if (Object.is(a, b)) return true;
            if (typeof a !== "object" || typeof b !== "object" || a === null || b === null) return false;
            if (Object.getPrototypeOf(a) !== Object.getPrototypeOf(b)) return false;
            if (a instanceof Map) {
              if (a.size !== b.size) return false;
              for (const [key, value] of a) if (!b.has(key) || !deepEqual(value, b.get(key))) return false;
              return true;
            }
            if (a instanceof Set) {
              if (a.size !== b.size) return false;
              for (const value of a) if (!b.has(value)) return false;
              return true;
            }
            const keys = Object.keys(a);
            if (keys.length !== Object.keys(b).length) return false;
            for (const key of keys) {
              if (!Object.prototype.hasOwnProperty.call(b, key) || !deepEqual(a[key], b[key])) return false;
            }
            return true;
          }
          function assert(value, message) {
            if (!value) throw new Error(message || "assertion failed");
          }
          assert.ok = assert;
          assert.strictEqual = function (actual, expected, message) {
            if (!Object.is(actual, expected)) fail(message, actual, expected);
          };
          // The probes load node:assert/strict, where equal is strictEqual.
          assert.equal = assert.strictEqual;
          assert.deepStrictEqual = function (actual, expected, message) {
            if (!deepEqual(actual, expected)) fail(message, actual, expected);
          };
          return function (name) {
            if (name === "node:assert/strict" || name === "node:assert" || name === "assert") return assert;
            throw new Error("V8 has no module " + name);
          };
        })();
        """.trimIndent()
}
