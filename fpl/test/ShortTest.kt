import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.io.FileReader
import java.io.StringReader

class ShorttTest {
    fun runTest(prog: String, expected: String) {
        val lexers = listOf(
            Lexer(StringReader(prog), "input.fpl"),
            Lexer(FileReader("stdlib/printFloat.fpl"), "stdlib/printFloat.fpl")
        )
        val output = compile(lexers, StopAt.EXECUTE)
        assertEquals(expected, output)
    }

    @Test
    fun basicShort() {
        val prog = """
            extern fun print(x:Int)

            fun foo(x:Short) -> Int 
                return x + 1          
                        
            fun main()
                print(foo(41s))

        """.trimIndent()

        val expected = """
            42
        """.trimIndent()

        runTest(prog, expected)
    }

    @Test
    fun arrayOfShort() {
        val prog = """
            extern fun print(x:Int)

            fun sum(arr: Array<Short>) -> Int
                var total = 0
                for i in arr
                    total = total + i
                return total          
                        
            fun main()
                val arr = new Array<Short>[1S, 2S, 3S, 4S, 5S]
            
                print(sum(arr))

        """.trimIndent()

        val expected = """
            15
        """.trimIndent()

        runTest(prog, expected)
    }

    @Test
    fun structWithShortField() {
        val prog = """
            extern fun print(x:Int)

            struct Point(x: Short, y: Short)

            fun main()
                val p = Point(10S, 20S)
                print(p.x + p.y)

        """.trimIndent()

        val expected = """
            30
        """.trimIndent()

        runTest(prog, expected)
    }

    @Test
    fun inlineArrayTest() {
        val prog = """
            extern fun print(x:Int)
            class Foo
                var a: Int
                val b: InlineArray<Short>(4) 

            fun main()
                val a = new Foo()
                a.a = 10
                a.b[0] = 1S
                a.b[1] = 2S
                a.b[2] = 3S
                a.b[3] = 4S
                
                var total = a.a
                for i in 0..3
                    total = total + a.b[i]
                print(total)

        """.trimIndent()

        val expected = """
            20
        """.trimIndent()

        runTest(prog, expected)
    }

    @Test
    fun classShortFieldTest() {
        val prog = """
            extern fun print(x:Int)
            class Foo
                var a: Short
                var b: Short
                var c : Int

            fun main()
                val a = new Foo()
                a.a = 42S
                a.b = 0S
                a.c = 10
                print(a.a + a.b + a.c)

        """.trimIndent()

        val expected = """
            52
        """.trimIndent()

        runTest(prog, expected)
    }
}
