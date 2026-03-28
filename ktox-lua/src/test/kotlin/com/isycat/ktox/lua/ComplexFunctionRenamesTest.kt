package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

class ComplexFunctionRenamesTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-potato").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    @Test
    fun `debug potato class`() {
        val source =
            """
            import com.isycat.ktox.annotations.NativeName

            class Potato {
                @set:NativeName("SetName")
                @get:NativeName("GetName")
                var name: String
                
                init {
                    name = "Potato"
                }
                
                private var _address: String = ""
                @set:NativeName("SetAddress")
                @get:NativeName("GetAddress")
                var address: String
                    get() = _address
                    set(value) {
                        _address = value
                    }

                val x: Int get() = 42
                var y: Int
                    get() {
                        return 25
                    }
                    set(value) {
                        println("heyyy ${"$"}value")
                    }
            }

            fun main() {
                val p = Potato()
                println("My name is ${'$'}{p.name}")
                p.name = "Potato2"
                println("My name is now ${'$'}{p.name}")
                println(p.x)
                println(p.y)
                p.y = 23
            }
            """.trimIndent()
        val file = File(tempDir, "Main.kt").apply { writeText(source) }
        val lua = transpiler.transpile(file, allSourceFiles = listOf(file))
        println("=== ACTUAL LUA OUTPUT ===")
        println(lua)
        println("=== END ===")
        assertContains(
            lua,
            """
            Potato = {}
            Potato.__index = Potato
            
            function Potato:new()
                local self = setmetatable({}, Potato)
                self.name = nil
                self.name = "Potato"
                self._address = ""
                return self
            end
            
            function Potato:GetName()
                return self.name
            end
            
            function Potato:SetName(value)
                self.name = value
            end
            
            function Potato:GetAddress()
                return self._address
            end
            
            function Potato:SetAddress(value)
                self._address = value
            end
            
            function Potato:getX()
                return 42
            end
            
            function Potato:getY()
                return 25
            end
            
            function Potato:setY(value)
                println("heyyy " .. tostring(value))
            end

            function Potato:toString()
                local mt = getmetatable(self)
                setmetatable(self, nil)
                local s = tostring(self)
                setmetatable(self, mt)
                return "Potato@" .. (s:match(": (.+)${'$'}") or s)
            end
            Potato.__tostring = function(a) return a:toString() end

            local function main()
                local p = Potato:new()
                println("My name is " .. tostring(p:GetName()))
                p:SetName("Potato2")
                println("My name is now " .. tostring(p:GetName()))
                println(p:getX())
                println(p:getY())
                p:setY(23)
            end
            
            
            -- Auto-generated call to main function
            main()
            """.trimIndent(),
        )

        assertFalse(
            lua.contains("function Potato:getName"),
            "@get:NativeName(\"GetName\") replaces name of getter",
        )
        assertFalse(
            lua.contains("function Potato:setName"),
            "@set:NativeName(\"SetName\") replaces name of setter",
        )
    }
}
