import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.StringReader

// Tests for Long type (64-bit integers)

class LongTests {

    val printHexFunc = """
            
            extern fun print(a:Char)
            extern fun printHex(a:Int)
            fun printHex(a:Long)
                var v = a
                for i in 0..15
                    val digit = ((v lsr 60) & 0xFL) as Int
                    val hexChar = if digit<10 then ('0' + digit) else ('A' + digit - 10)
                    print(hexChar as Char)
                    v = v lsl 4
                print('\n')
            end fun
    """.trimIndent()

    fun runTest(prog: String, expected: String) {
        val lexers = listOf(Lexer(StringReader(prog + printHexFunc), "input.fpl"))
        val output = compile(lexers, StopAt.EXECUTE)
        assertEquals(expected, output)
    }

    @Test
    fun printHex() {
        // Test printing a long literal in hexadecimal
        val prog = """         
            fun main()
                printHex(0x123456789ABCDEFL)
        """.trimIndent()

        val expected = """
            0123456789ABCDEF
            
        """.trimIndent()

        runTest(prog, expected)
    }

    @Test
    fun longVariables() {
        // Test declaring and using Long variables
        val prog = """
            fun main()
                val a:Long = 0x1234567890ABCDEFL
                var b:Long = 0xFEDCBA0987654321L
                printHex(a)
                printHex(b)
        """.trimIndent()

        val expected = """
            1234567890ABCDEF
            FEDCBA0987654321
            
        """.trimIndent()

        runTest(prog, expected)
    }

    @Test
    fun longShiftLeft() {
        // Test left shift operator (lsl)
        val prog = """
            fun main()
                val a:Long = 0x0000000000000001L
                printHex(a lsl 4)
                printHex(a lsl 8)
                printHex(a lsl 32)
                printHex(a lsl 60)
        """.trimIndent()

        val expected = """
            0000000000000010
            0000000000000100
            0000000100000000
            1000000000000000
            
        """.trimIndent()

        runTest(prog, expected)
    }

    @Test
    fun longShiftRightLogical() {
        // Test logical right shift operator (lsr)
        val prog = """
            fun main()
                val a:Long = 0x8000000000000000L
                printHex(a lsr 4)
                printHex(a lsr 8)
                printHex(a lsr 32)
                printHex(a lsr 60)
        """.trimIndent()

        val expected = """
            0800000000000000
            0080000000000000
            0000000080000000
            0000000000000008
            
        """.trimIndent()

        runTest(prog, expected)
    }

    @Test
    fun longShiftRightArithmetic() {
        // Test arithmetic right shift operator (asr)
        val prog = """
            fun main()
                val a:Long = 0x8000000000000000L
                printHex(a asr 4)
                printHex(a asr 8)
                printHex(a asr 32)
                printHex(a asr 60)
        """.trimIndent()

        val expected = """
            F800000000000000
            FF80000000000000
            FFFFFFFF80000000
            FFFFFFFFFFFFFFF8
            
        """.trimIndent()

        runTest(prog, expected)
    }

    @Test
    fun longShiftPositiveNumber() {
        // Test arithmetic right shift on positive number (should behave like logical shift)
        val prog = """
            fun main()
                val a:Long = 0x7FFFFFFFFFFFFFFFL
                printHex(a asr 4)
                printHex(a asr 32)
        """.trimIndent()

        val expected = """
            07FFFFFFFFFFFFFF
            000000007FFFFFFF
            
        """.trimIndent()

        runTest(prog, expected)
    }

    @Test
    fun longAddition() {
        // Test addition of two Longs
        val prog = """
            fun main()
                val a:Long = 0x0000000000000001L
                val b:Long = 0x0000000000000002L
                printHex(a + b)
                
                val c:Long = 0x1111111111111111L
                val d:Long = 0x2222222222222222L
                printHex(c + d)
                
                val e:Long = 0xFFFFFFFFFFFFFFFFL
                val f:Long = 0x0000000000000001L
                printHex(e + f)
        """.trimIndent()

        val expected = """
            0000000000000003
            3333333333333333
            0000000000000000
            
        """.trimIndent()

        runTest(prog, expected)
    }

    @Test
    fun longAdditionCarry() {
        // Test addition with carries between 32-bit words
        val prog = """
            fun main()
                val a:Long = 0x00000000FFFFFFFFL
                val b:Long = 0x0000000000000001L
                printHex(a + b)
                
                val c:Long = 0x0000000100000000L
                val d:Long = 0x00000000FFFFFFFFL
                printHex(c + d)
        """.trimIndent()

        val expected = """
            0000000100000000
            00000001FFFFFFFF
            
        """.trimIndent()

        runTest(prog, expected)
    }

    @Test
    fun longBitwiseAnd() {
        // Test bitwise AND operator
        val prog = """
            fun main()
                val a:Long = 0xFFFFFFFFFFFFFFFFl
                val b:Long = 0x0F0F0F0F0F0F0F0FL
                printHex(a & b)
                
                val c:Long = 0xAAAAAAAAAAAAAAAAL
                val d:Long = 0x5555555555555555L
                printHex(c & d)
        """.trimIndent()

        val expected = """
            0F0F0F0F0F0F0F0F
            0000000000000000
            
        """.trimIndent()

        runTest(prog, expected)
    }

    @Test
    fun longBitwiseOr() {
        // Test bitwise OR operator
        val prog = """
            fun main()
                val a:Long = 0xF0F0F0F0F0F0F0F0L
                val b:Long = 0x0F0F0F0F0F0F0F0FL
                printHex(a | b)
                
                val c:Long = 0xAAAAAAAAAAAAAAAAL
                val d:Long = 0x5555555555555555L
                printHex(c | d)
        """.trimIndent()

        val expected = """
            FFFFFFFFFFFFFFFF
            FFFFFFFFFFFFFFFF
            
        """.trimIndent()

        runTest(prog, expected)
    }

    @Test
    fun longBitwiseXor() {
        // Test bitwise XOR operator
        val prog = """
            fun main()
                val a:Long = 0xFFFFFFFFFFFFFFFFl
                val b:Long = 0x0F0F0F0F0F0F0F0FL
                printHex(a ^ b)
                
                val c:Long = 0xAAAAAAAAAAAAAAAAL
                val d:Long = 0x5555555555555555L
                printHex(c ^ d)
                
                val e:Long = 0x123456789ABCDEFL
                printHex(e ^ e)
        """.trimIndent()

        val expected = """
            F0F0F0F0F0F0F0F0
            FFFFFFFFFFFFFFFF
            0000000000000000
            
        """.trimIndent()

        runTest(prog, expected)
    }

    @Test
    fun longEquality() {
        // Test equality comparison
        val prog = """
            fun main()
                val a:Long = 0x123456789ABCDEFL
                val b:Long = 0x123456789ABCDEFL
                val c:Long = 0xFEDCBA0987654321L
                
                print(if a = b then 'Y' else 'N')
                print(if a = c then 'Y' else 'N')
                print(if b = c then 'Y' else 'N')
        """.trimIndent()

        val expected = """
            YNN
        """.trimIndent()

        runTest(prog, expected)
    }

    @Test
    fun longInequality() {
        // Test inequality comparison
        val prog = """
            fun main()
                val a:Long = 0x123456789ABCDEFL
                val b:Long = 0x123456789ABCDEFL
                val c:Long = 0xFEDCBA0987654321L
                
                print(if a != b then 'Y' else 'N')
                print(if a != c then 'Y' else 'N')
                print(if b != c then 'Y' else 'N')
        """.trimIndent()

        val expected = """
            NYY
        """.trimIndent()

        runTest(prog, expected)
    }

    @Test
    fun castIntToLong() {
        // Test casting Int to Long
        val prog = """
            fun main()
                val a:Int = 0x12345678
                val b:Long = a as Long
                printHex(b)
                
                val c:Int = -1
                val d:Long = c as Long
                printHex(d)
        """.trimIndent()

        val expected = """
            0000000012345678
            FFFFFFFFFFFFFFFF
            
        """.trimIndent()

        runTest(prog, expected)
    }

    @Test
    fun castLongToInt() {
        // Test casting Long to Int (truncation)
        val prog = """
            fun main()
                val a:Long = 0x123456789ABCDEFL
                val b:Int = a as Int
                printHex(b)
                print('\n')
                
                val c:Long = 0xFFFFFFFF00000000L
                val d:Int = c as Int
                printHex(d)
        """.trimIndent()

        val expected = """
            89ABCDEF
            00000000
        """.trimIndent()

        runTest(prog, expected)
    }

    @Test
    fun longComplexExpression() {
        // Test combining multiple operations
        val prog = """
            fun main()
                val a:Long = 0x00000000FFFFFFFFL
                val b:Long = 0xFFFFFFFF00000000L
                val c:Long = ((a lsl 32) | (b lsr 32)) & 0xFFFF0000FFFF0000L
                printHex(c)
                
                val x:Long = 0x1234567890ABCDEFL
                val y:Long = 0x0F0F0F0F0F0F0F0FL
                val z:Long = (x & y) + ((x | y) lsr 4)
                printHex(z)
        """.trimIndent()

        val expected = """
            FFFF0000FFFF0000
            03F7FBFFFA060A0D
            
        """.trimIndent()

        runTest(prog, expected)
    }

    @Test
    fun longWithVariableReassignment() {
        // Test mutable Long variables
        val prog = """
            fun main()
                var a:Long = 0x0000000000000001L
                printHex(a)
                a = a lsl 8
                printHex(a)
                a = a + 0x0000000000000002L
                printHex(a)
                a = a & 0xFFFFFFFFFFFFFF00L
                printHex(a)
        """.trimIndent()

        val expected = """
            0000000000000001
            0000000000000100
            0000000000000102
            0000000000000100
            
        """.trimIndent()

        runTest(prog, expected)
    }

    @Test
    fun longZeroAndMaxValues() {
        // Test edge case values
        val prog = """
            fun main()
                val zero:Long = 0x0000000000000000L
                val max:Long = 0xFFFFFFFFFFFFFFFFL
                printHex(zero)
                printHex(max)
                printHex(zero + max)
                printHex(max & zero)
                printHex(max | zero)
        """.trimIndent()

        val expected = """
            0000000000000000
            FFFFFFFFFFFFFFFF
            FFFFFFFFFFFFFFFF
            0000000000000000
            FFFFFFFFFFFFFFFF
            
        """.trimIndent()

        runTest(prog, expected)
    }

    @Test
    fun constArrayBasic() {
        // Test basic Long array creation and access

        val prog = """
            const arr = const Array<Long> [0x1111111111112222L, 0x2222222222223333L, 0x3333333333334444L]
            
            fun main()
                printHex(arr[0])
                printHex(arr[1])
                printHex(arr[2])
        """.trimIndent()

        val expected = """
            1111111111112222
            2222222222223333
            3333333333334444
            
        """.trimIndent()

        runTest(prog, expected)
    }

    @Test
    fun longArrayModification() {
        // Test modifying Long array elements
        val prog = """
            fun main()

                var arr = new Array<Long>[0x0000000000000001L, 0x0000000000000002L, 0x0000000000000003L]
                printHex(arr[0])
                arr[0] = 0xFFFFFFFFFFFFFFFFL
                printHex(arr[0])
                arr[1] = arr[1] lsl 32
                printHex(arr[1])
                arr[2] = arr[0] & arr[2]
                printHex(arr[2])
        """.trimIndent()

        val expected = """
            0000000000000001
            FFFFFFFFFFFFFFFF
            0000000200000000
            0000000000000003
            
        """.trimIndent()

        runTest(prog, expected)
    }

    @Test
    fun longArrayIteration() {
        // Test iterating over Long arrays
        val prog = """
            fun main()
                val arr = new Array<Long>[0x1000000000000000L, 0x2000000000000000L, 0x3000000000000000L, 0x4000000000000000L]
                for i in 0..3
                    printHex(arr[i])
        """.trimIndent()

        val expected = """
            1000000000000000
            2000000000000000
            3000000000000000
            4000000000000000
            
        """.trimIndent()

        runTest(prog, expected)
    }

    @Test
    fun longArrayOperations() {
        // Test performing operations on array elements
        val prog = """
            fun main()
                val arr = new Array<Long>[0x00000000FFFFFFFFL, 0xFFFFFFFF00000000L, 0x0F0F0F0F0F0F0F0FL]
                printHex(arr[0] | arr[1])
                printHex(arr[0] & arr[2])
                printHex(arr[1] lsr 32)
                printHex(arr[0] + arr[1])
        """.trimIndent()

        val expected = """
            FFFFFFFFFFFFFFFF
            000000000F0F0F0F
            00000000FFFFFFFF
            FFFFFFFFFFFFFFFF
            
        """.trimIndent()

        runTest(prog, expected)
    }

    @Test
    fun longArrayWithComputation() {
        // Test building array with computed values
        val prog = """
            fun main()
                var arr = new Array<Long>[0L,0L,0L,0L,0L]
                var val_:Long = 1L
                for i in 0..4
                    arr[i] = val_
                    val_ = val_ lsl 8
                for i in 0..4
                    printHex(arr[i])
        """.trimIndent()

        val expected = """
            0000000000000001
            0000000000000100
            0000000000010000
            0000000001000000
            0000000100000000
            
        """.trimIndent()

        runTest(prog, expected)
    }

    @Test
    fun longArraySum() {
        // Test summing array elements
        val prog = """
            fun main()
                val arr = new Array<Long>[0x1111111111111111L, 0x2222222222222222L, 0x3333333333333333L, 0x4444444444444444L]
                var sum:Long = 0L
                for i in 0..3
                    sum = sum + arr[i]
                printHex(sum)
        """.trimIndent()

        val expected = """
            AAAAAAAAAAAAAAAA
            
        """.trimIndent()

        runTest(prog, expected)
    }

    @Test
    fun longArrayWithCasts() {
        // Test Long arrays with casting from Int
        val prog = """
            fun main()
                var arr = new Array<Long> [0L, 0L, 0L]
                arr[0] = 0x12345678 as Long
                arr[1] = 0xABCDEF01 as Long
                arr[2] = (-1) as Long
                for i in 0..2
                    printHex(arr[i])
        """.trimIndent()

        val expected = """
            0000000012345678
            FFFFFFFFABCDEF01
            FFFFFFFFFFFFFFFF
            
        """.trimIndent()

        runTest(prog, expected)
    }

    @Test
    fun functionReturningLong() {
        val prog = """
            fun getMagicNumber() -> Long
                return 0xDEADBEEFDEADF00DL
            
            fun main()
                val magic:Long = getMagicNumber()
                printHex(magic)
        """.trimIndent()

        val expected = """
            DEADBEEFDEADF00D
            
        """.trimIndent()

        runTest(prog, expected)
    }

//    @Test
//    fun longArrayIndexExpression() {
//        // Test using expressions as array indices
//        val prog = """
//            fun main()
//                val arr = new Array<Long>[0x1L, 0x2L, 0x4L, 0x8L, 0x10L]
//                val idx:Int = 2
//                printHex(arr[idx])
//                printHex(arr[idx + 1])
//                printHex(arr[0] lsl (arr[3] as Int))
//        """.trimIndent()
//
//        val expected = """
//            0000000000000004
//            0000000000000008
//            0000000000000100
//
//        """.trimIndent()
//
//        runTest(prog, expected)
//    }

    @Test
    fun longInStruct() {
        val prog = """
            struct S(a:Long, b:Int)
            
            fun main()
                val s = S(0x1234567890ABCDEFL, 42)
                printHex(s.a)
                printHex(s.b)
        """.trimIndent()

        val expected = """
            1234567890ABCDEF
            0000002A
        """.trimIndent()

        runTest(prog, expected)
    }
}