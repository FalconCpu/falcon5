import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.io.FileReader
import java.io.StringReader

class StructTest {
    fun runTest(prog: String, expected: String) {
        val lexers = listOf(
            Lexer(StringReader(prog), "input.fpl"),
            Lexer(FileReader("stdlib/printFloat.fpl"), "stdlib/printFloat.fpl")
        )
        val output = compile(lexers, StopAt.EXECUTE)
        assertEquals(expected, output)
    }

    @Test
    fun basicStruct() {
        val prog = """
            extern fun print(x:String)
            struct Point(x: Float, y: Float, name:String)
                        
            fun main()
                val a = Point(1.0, 2.0, "A")
                print(a.name)

        """.trimIndent()

        val expected = """
            A
        """.trimIndent()

        runTest(prog, expected)
    }

    @Test
    fun structFieldsAreImmutable() {
        val prog = """
            extern fun print(x:String)
            struct Point(x: Float, y: Float, name:String)
                        
            fun main()
                val a = Point(1.0, 2.0, "A")
                a.name = "B"  # Error: cannot assign to immutable field
                print(a.name)

        """.trimIndent()

        val expected = """
            input.fpl:6.7-6.10:  Field name is not mutable
        """.trimIndent()

        runTest(prog, expected)
    }

    @Test
    fun assignToStructVar() {
        val prog = """
            extern fun print(x:String)
            struct Point(x: Float, y: Float, name:String)
                        
            fun main()
                var r = Point(1.0, 2.0, "A")
                r = Point(3.0, 4.0, "B")
                print(r.name)

        """.trimIndent()

        val expected = """
            B
        """.trimIndent()

        runTest(prog, expected)
    }

    @Test
    fun copyStructVar() {
        val prog = """
            extern fun print(x:String)
            struct Point(x: Float, y: Float, name:String)
                        
            fun main()
                var r = Point(1.0, 2.0, "A")
                var s = r
                print(s.name)

        """.trimIndent()

        val expected = """
            A
        """.trimIndent()

        runTest(prog, expected)
    }

    @Test
    fun arrayOfStruct() {
        val prog = """
            extern fun print(x:String)
            struct Point(x: Float, y: Float, name:String)
                        
            fun main()
                val a = new Array<Point>(3)
                a[0] = Point(1.0, 2.0, "A")
                a[1] = Point(3.0, 4.0, "B")
                a[2] = Point(5.0, 6.0, "C")
                print(a[0].name)

        """.trimIndent()

        val expected = """
            A
        """.trimIndent()

        runTest(prog, expected)
    }

    @Test
    fun structAsParameter() {
        val prog = """
            extern fun print(x:String)
            struct Point(x: Float, y: Float, name:String)
                        
            fun printPoint(p: Point)
                print(p.x)
                print(" ")
                print(p.y)
                print(" ")
                print(p.name)
                print("\n")
                        
            fun main()
                val a = Point(1.0, 2.0, "A")
                printPoint(a)

        """.trimIndent()

        val expected = """
            1 2 A

        """.trimIndent()

        runTest(prog, expected)
    }

    @Test
    fun structAsReturn() {
        val prog = """
            extern fun print(x:String)
            struct Point(x: Int, y: Int, name:String)
                        
            fun makePoint(x: Int, y: Int, name:String) -> Point
                return Point(x, y, name)
                        
            fun main()
                val a = makePoint(1, 2, "A")
                print(a.name)

        """.trimIndent()

        val expected = """
            A
        """.trimIndent()

        runTest(prog, expected)
    }

    @Test
    fun classContainingStruct() {
        val prog = """
            extern fun print(x:String)
            struct Point(x: Float, y: Float, name:String)
            class Line(val start: Point, val ending: Point)
                        
            fun printLine(l:Line)
                print("Start: ")
                print(l.start.x)
                print(" ")
                print(l.start.y)
                print(" ")
                print(l.start.name)
                print("\n")
                print("End: ")
                print(l.ending.x)
                print(" ")
                print(l.ending.y)
                print(" ")
                print(l.ending.name)
                print("\n")
                        
            fun main()
                val a = new Line(Point(1.0, 2.0, "A"), Point(3.0, 4.0, "B"))
                printLine(a)

        """.trimIndent()

        val expected = """
            Start: 1 2 A
            End: 3 4 B

        """.trimIndent()

        runTest(prog, expected)
    }

    @Test
    fun argAliasResult() {
        // This test demonstrates an existing BUG in the compiler where
        // an argument that is a struct alias the return value struct
        // causes incorrect code generation.

        val prog = """
            extern fun print(i:Int)
            struct Point(x:Int, y:Int)
            
            fun swap(p: Point) -> Point
                return Point(p.y, p.x)
            end
            
            fun main()
                var a = Point(1, 2)
                a = swap(a)
                print(a.x)
                print(a.y)
            end
        """.trimIndent()

        // Expected output is "21", but due to the bug it produces "22"
        val expected = """
            21
        """.trimIndent()

        runTest(prog, expected)
    }

    @Test
    fun fieldAsStruct() {
        val prog = """
            extern fun print(i:Int)
            extern fun print(x:String)

            struct FaceColor(r:Float, g:Float, b:Float)

            # Represents a single triangle face with vertex indices and per-vertex colors
            class Face
                var v1:Int      # Index into Object3D's vertex list
                var v2:Int
                var v3:Int
                var color1:FaceColor
                var color2:FaceColor
                var color3:FaceColor
                
            fun createFace(v1:Int, v2:Int, v3:Int, c1:FaceColor, c2:FaceColor, c3:FaceColor) -> Face
                val f = new Face()
                f.v1 = v1
                f.v2 = v2
                f.v3 = v3
                f.color1 = c1
                f.color2 = c2
                f.color3 = c3
                return f
            end
                
            fun printFace(f:Face)
                print("Vertices: ")
                print(f.v1)
                print(", ")
                print(f.v2)
                print(", ")
                print(f.v3)
                print("\n")
                print("Colors: ")
                print("C1(")
                print(f.color1.r)
                print(", ")
                print(f.color1.g)
                print(", ")
                print(f.color1.b)
                print(") ")
                print("C2(")
                print(f.color2.r)
                print(", ")
                print(f.color2.g)
                print(", ")
                print(f.color2.b)
                print(") ")
                print("C3(")
                print(f.color3.r)
                print(", ")
                print(f.color3.g)
                print(", ")
                print(f.color3.b)
                print(")\n")
            end
                
            fun main()
                val f = createFace(0, 1, 2, FaceColor(1.0, 0.0, 0.0), FaceColor(0.0, 1.0, 0.0), FaceColor(0.0, 0.0, 1.0))
                printFace(f)
                


        """.trimIndent()

        val expected = """
            Vertices: 0, 1, 2
            Colors: C1(1, 0, 0) C2(0, 1, 0) C3(0, 0, 1)
            
        """.trimIndent()

        runTest(prog, expected)
    }


    @Test
    fun constStruct() {
        val prog = """
            extern fun print(x:String)
            struct Point(x: Int, y: Int, name:String)

            const a = Point(1, 2, "A")
                        
            fun main()
                print(a.name)

        """.trimIndent()

        val expected = """
            A
        """.trimIndent()

        runTest(prog, expected)
    }

    @Test
    fun structReturnInline() {
        val prog = """
            extern fun print(x:String)
            
            struct Matrix(
                m : InlineArray<Float>(16) )
             
            fun makeMatrix() -> Matrix
                val r = InlineArray<Float>(16)
                for i in 0..15
                    r[i] = i as Float
                return Matrix(r)
            end
                                    
            fun main()
                val a = makeMatrix()    
                for i in 0..15
                    print(a.m[i])
                    print(" ")
                end

        """.trimIndent()

        val expected = """
            0 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 
        """.trimIndent()

        runTest(prog, expected)
    }



}
