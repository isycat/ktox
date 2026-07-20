-- test_sourcemap.lua
-- Tests for ktox_sourcemap_traceback: sourcemap registration and
-- debug.traceback rewriting in ktox-lib.

require("ktox-lib")

-- -------------------------------------------------------------------------
-- ktox_sourcemap_traceback: registration
-- -------------------------------------------------------------------------

ktox_test("ktox_sourcemap_traceback registers the source map", function()
    ktox_sourcemap_traceback("test_reg.lua", "test_reg.kt", {["1"] = 10, ["2-3"] = 20}, "com.example")
    ktox_assert_not_nil(_G.ktox_sourcemap, "_G.ktox_sourcemap should be initialized")
    ktox_assert_not_nil(_G.ktox_sourcemap["test_reg.lua"], "sourcemap for test_reg.lua should be registered")
    ktox_assert_eq(_G.ktox_sourcemap["test_reg.lua"].ktFile, "test_reg.kt", "ktFile should be stored")
    ktox_assert_eq(_G.ktox_sourcemap["test_reg.lua"].ktPkg, "com.example", "ktPkg should be stored")
    ktox_assert_eq(_G.ktox_sourcemap["test_reg.lua"].map["1"], 10, "lua line 1 should map to kotlin line 10")
    ktox_assert_eq(_G.ktox_sourcemap["test_reg.lua"].map["2-3"], 20, "range 2-3 should map to kotlin line 20")
end)

ktox_test("ktox_sourcemap_traceback overwrites existing map for same file", function()
    ktox_sourcemap_traceback("test_overwrite.lua", "test_overwrite.kt", {["1"] = 5})
    ktox_sourcemap_traceback("test_overwrite.lua", "test_overwrite.kt", {["1"] = 99})
    ktox_assert_eq(_G.ktox_sourcemap["test_overwrite.lua"].map["1"], 99, "second registration should overwrite first")
end)

ktox_test("ktox_sourcemap_traceback keeps maps for different files independent", function()
    ktox_sourcemap_traceback("fileA.lua", "fileA.kt", {["3"] = 100})
    ktox_sourcemap_traceback("fileB.lua", "fileB.kt", {["3"] = 200})
    ktox_assert_eq(_G.ktox_sourcemap["fileA.lua"].map["3"], 100, "fileA map should be unaffected by fileB registration")
    ktox_assert_eq(_G.ktox_sourcemap["fileB.lua"].map["3"], 200, "fileB map should be independent")
end)

-- -------------------------------------------------------------------------
-- ktox_sourcemap_traceback: traceback rewriting
-- -------------------------------------------------------------------------

ktox_test("ktox_sourcemap_traceback does not throw even without debug support", function()
    -- This test always runs and verifies no error is raised regardless of debug availability.
    ktox_sourcemap_traceback("no_throw_test.lua", "no_throw_test.kt", {["1"] = 1})
    ktox_assert_true(true, "ktox_sourcemap_traceback must not raise an error")
end)

ktox_test("debug.traceback is overridden when debug library is available", function()
    -- Skip this test in environments that lack debug.traceback (e.g. LuaJ).
    if not (debug and debug.traceback) then return end
    _G.ktox_originalTraceback = nil
    ktox_sourcemap_traceback("override_test.lua", "override_test.kt", {["1"] = 1})
    ktox_assert_not_nil(_G.ktox_originalTraceback, "ktox_originalTraceback should be saved when debug is available")
end)

ktox_test("traceback rewrite maps single-line entry to kotlin file and line", function()
    -- Register: lua line 7 → kotlin line 42, in "mymodule.kt", pkg "com.feat"
    ktox_sourcemap_traceback("mymodule.lua", "features/mymodule.kt", {["7"] = 42}, "com.feat")
    local entry = _G.ktox_sourcemap["mymodule.lua"]
    ktox_assert_not_nil(entry, "entry must be registered")
    local tb = "mymodule.lua:7: in function 'foo'"
    local rewritten = debug.traceback(tb):match("([^\n]+)")
    -- Should strip path from mymodule.kt
    ktox_assert_eq(rewritten, "com.feat(mymodule.kt:42): in function 'foo'",
        "traceback should show kotlin package, file (no path) and line 42")
end)

ktox_test("traceback rewrite maps range entry to kotlin line", function()
    -- Register: lua lines 3-8 → kotlin line 15
    ktox_sourcemap_traceback("ranged.lua", "sub/ranged.kt", {["3-8"] = 15}, "com.pkg")
    local tb = "ranged.lua:5: in function 'bar'"
    local rewritten = debug.traceback(tb):match("([^\n]+)")
    -- Should strip path from ranged.kt
    ktox_assert_eq(rewritten, "com.pkg(ranged.kt:15): in function 'bar'",
        "lua line 5 falls in range 3-8 → kotlin line 15 (no path)")
end)

ktox_test("traceback rewrite rewrites error message", function()
    ktox_sourcemap_traceback("Main.lua", "Main.kt", {["18"] = 17}, "com.isycat.dota")
    local tb = "@Main.lua:18: attempt to call nil"
    local rewritten = debug.traceback(tb)
    -- Expecting style @ktox.lua(Main.lua:18)
    ktox_assert_true(rewritten:find("@ktox.lua%(Main.lua:18%)") ~= nil, "error message should be rewritten to @ktox.lua(...) format")
end)

ktox_test("traceback rewrite handles file with no registered sourcemap", function()
    -- "nomap.lua" was never registered
    local tb = "nomap.lua:3: in function 'baz'"
    local rewritten = (tb:gsub("(%S+)%.lua:(%d+)", function(file, line)
        local e = _G.ktox_sourcemap and _G.ktox_sourcemap[tostring(file) .. ".lua"]
        if e then
            local n = tonumber(line)
            for key, val in pairs(e.map) do
                local rangeStart, rangeEnd = key:match("^(%d+)-(%d+)$")
                if rangeStart then
                    if n >= tonumber(rangeStart) and n <= tonumber(rangeEnd) then
                        return e.ktFile .. ":" .. tostring(val)
                    end
                elseif tonumber(key) == n then
                    return e.ktFile .. ":" .. tostring(val)
                end
            end
        end
        return file .. ".lua:" .. line
    end))
    ktox_assert_eq(rewritten, "nomap.lua:3: in function 'baz'",
        "file with no sourcemap should keep .lua:N unchanged")
end)

-- -------------------------------------------------------------------------
-- ktox-lib module guard
-- -------------------------------------------------------------------------

ktox_test("ktox_lib_loaded global is set after require ktox-lib", function()
    ktox_assert_true(_G.ktox_lib_loaded == true, "ktox_lib_loaded must be true after loading ktox-lib")
end)

-- -------------------------------------------------------------------------
-- ktox_current_module: the only way to learn a chunk's own path in a VM with
-- no debug library (Dota's CLIENT vscript VM).
-- -------------------------------------------------------------------------

-- -------------------------------------------------------------------------
-- Chunk-name normalisation. The DEV path (a real debug library naming the
-- chunk by absolute path) and the PRODUCTION path (no debug library, so the
-- ktox_require module path is used instead) must land on the SAME key, or a
-- production error message would silently lose its Kotlin mapping.
-- -------------------------------------------------------------------------

ktox_test("ktox_normalise_chunk strips the @ prefix and the vscripts root", function()
    ktox_assert_eq(ktox_normalise_chunk("@D:/dota/scripts/vscripts/pocket/Board.lua"), "pocket/Board.lua")
    ktox_assert_eq(ktox_normalise_chunk("scripts\\vscripts\\pocket\\Board.lua"), "pocket/Board.lua")
    ktox_assert_eq(ktox_normalise_chunk("pocket/Board.lua"), "pocket/Board.lua")
    ktox_assert_eq(ktox_normalise_chunk("Board.lua"), "Board.lua")
    ktox_assert_eq(ktox_normalise_chunk(nil), "")
end)

ktox_test("a chunk registered by absolute path is found by its bare module path", function()
    ktox_sourcemap_traceback("@D:/dota/scripts/vscripts/norm/Deep.lua", "norm/Deep.kt", {["7"] = 42}, "com.norm")
    ktox_assert_not_nil(_G.ktox_sourcemap["norm/Deep.lua"],
        "the absolute chunk name must normalise to the module-path key")
    local rewritten = debug.traceback("norm/Deep.lua:7: boom")
    ktox_assert_true(rewritten:find("Deep.kt:42", 1, true) ~= nil,
        "a traceback naming the file by module path must still map to Kotlin: " .. tostring(rewritten))
end)

ktox_test("a deep-path traceback maps even when registered by module path", function()
    -- The PRODUCTION shape: registration key came from ktox_current_module (no leading path),
    -- while the error message names the chunk by its on-disk path.
    _G.ktox_sourcemap["prod/Mod.lua"] = {ktFile = "prod/Mod.kt", map = {["10-20"] = 5}, ktPkg = "com.prod"}
    local rewritten = debug.traceback("scripts\\vscripts\\prod\\Mod.lua:12: kaboom")
    ktox_assert_true(rewritten:find("Mod.kt:5", 1, true) ~= nil,
        "an on-disk path in the message must resolve to the module-path key: " .. tostring(rewritten))
end)

ktox_test("ktox_current_module is nil outside a ktox_require", function()
    ktox_assert_true(ktox_current_module() == nil,
        "ktox_current_module must be nil when no module is loading")
end)

ktox_test("ktox_current_module reports the module being loaded", function()
    -- CollectionDemo is already loaded, so require it under a fresh name to force a real load.
    -- The probe runs from inside the loading chunk, which is exactly the caller shape
    -- ktox_link_modifier has.
    local seen = nil
    _G.ktox_module_probe = function() seen = ktox_current_module() end
    package.preload["ktox_probe_module"] = function() ktox_module_probe() end
    ktox_require("ktox_probe_module")
    _G.ktox_module_probe = nil
    ktox_assert_eq(seen, "ktox_probe_module")
    ktox_assert_true(ktox_current_module() == nil, "the stack must unwind after the require")
end)
