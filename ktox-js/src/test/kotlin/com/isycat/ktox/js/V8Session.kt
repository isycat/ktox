package com.isycat.ktox.js

import com.isycat.ktox.js.engine.V8Engine
import java.io.File
import java.io.InputStreamReader
import java.io.Writer
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * One V8 runner for a whole test JVM, where every check and every run used to start a runner of its own: a run is a
 * fresh Realm - a global scope of its own, as a new runner's - and a parse is the file evaluated behind a leading
 * `throw`, which V8 parses whole before it runs anything. A runner start was two thirds of a conformance program's time.
 *
 * A run that does not finish in time ends the runner, and the next call starts another. A script's `quit(code)` ends
 * its run with that code, as it ends a runner of its own.
 */
object V8Session {
    private const val DONE = "\u0001ktox-done "

    private var process: Process? = null
    private var input: Writer? = null
    private val chunks = LinkedBlockingQueue<String>()

    /** The runner's commands: `parse <file>` answers whether the file parses as a script; `run <file>|<file>…` runs them. */
    private val DRIVER =
        """
        let line;
        while ((line = readline()) !== undefined && line !== null) {
          if (line === "") continue;
          const sp = line.indexOf(" ");
          const op = line.substring(0, sp), arg = line.substring(sp + 1);
          let code = 0;
          const r = Realm.create();
          try {
            Realm.eval(r, "globalThis.quit = function (c) { throw { __ktox_quit: c === undefined ? 0 : c }; };");
            if (op === "parse") {
              const src = read(arg);
              const m = /^(\s*(?:(['"])use strict\2;?))/.exec(src);
              const head = m ? m[1] : "";
              try {
                Realm.eval(r, head + "throw 0;" + src.substring(head.length));
              } catch (e) {
                if (e !== 0) code = 1;
              }
            } else {
              for (const p of arg.split("|")) Realm.eval(r, read(p));
            }
          } catch (e) {
            if (e !== null && typeof e === "object" && "__ktox_quit" in e) {
              code = e.__ktox_quit;
            } else {
              code = 1;
              let text;
              try { text = (e && e.stack) ? String(e.stack) : String(e); } catch (x) { text = "an error"; }
              print("Uncaught " + text);
            }
          }
          Realm.dispose(r);
          write("\n" + "$DONE" + code + "\n");
        }
        """.trimIndent()

    private fun start(): Boolean {
        val runner = V8Engine.executable(V8TestEngine.engineDir)
        if (!runner.isFile) return false
        val driver = File.createTempFile("ktox-v8-session", ".js").apply { writeText(DRIVER); deleteOnExit() }
        val started = ProcessBuilder(runner.absolutePath, driver.absolutePath).redirectErrorStream(true).start()
        Runtime.getRuntime().addShutdownHook(Thread { started.destroyForcibly() })
        chunks.clear()
        Thread {
            InputStreamReader(started.inputStream, Charsets.UTF_8).use { reader ->
                val buffer = CharArray(8192)
                while (true) {
                    val n = reader.read(buffer)
                    if (n < 0) break
                    chunks.put(String(buffer, 0, n))
                }
            }
        }.apply {
            isDaemon = true
            start()
        }
        process = started
        input = started.outputStream.bufferedWriter(Charsets.UTF_8)
        return true
    }

    private fun stop() {
        process?.destroyForcibly()
        process = null
        input = null
    }

    /** Sends [command] and answers the exit code and output, or null when the runner died or ran out of time. */
    private fun send(
        command: String,
        timeoutSeconds: Long,
    ): V8Engine.Result? {
        if (process?.isAlive != true && !start()) return null
        val writer = input ?: return null
        try {
            writer.write(command)
            writer.write("\n")
            writer.flush()
        } catch (e: java.io.IOException) {
            stop()
            return null
        }
        val output = StringBuilder()
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds)
        while (true) {
            val marker = output.indexOf("\n$DONE")
            if (marker >= 0) {
                val end = output.indexOf("\n", marker + 1 + DONE.length)
                if (end >= 0) {
                    val code = output.substring(marker + 1 + DONE.length, end).trim().toIntOrNull() ?: 1
                    return V8Engine.Result(code, output.substring(0, marker), timedOut = false)
                }
            }
            val left = deadline - System.nanoTime()
            val chunk = if (left > 0) chunks.poll(left, TimeUnit.NANOSECONDS) else null
            if (chunk == null) {
                stop()
                return if (left <= 0) V8Engine.Result(-1, output.toString(), timedOut = true) else null
            }
            output.append(chunk)
        }
    }

    /** Whether [file] parses as a script; null when the session could not tell (the caller asks a runner of its own). */
    @Synchronized
    fun parses(file: File): Boolean? {
        val result = send("parse " + file.absolutePath, 60) ?: return null
        if (result.timedOut) return null
        return result.exitCode == 0
    }

    /**
     * Runs [scripts] one after another in one fresh global scope, as a runner given them runs them: the exit code
     * (non-zero for an uncaught error, a script's own for a `quit`) and what they printed.
     */
    @Synchronized
    fun run(
        scripts: List<File>,
        timeoutSeconds: Long = 120,
    ): V8Engine.Result =
        send("run " + scripts.joinToString("|") { it.absolutePath }, timeoutSeconds)
            ?: V8Engine.run(V8TestEngine.engineDir, scripts.map { it.absolutePath }, timeoutSeconds)
}
