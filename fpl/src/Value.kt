import kotlin.math.min

sealed class Value (val type:Type) {
    abstract fun emitRef(sb:StringBuilder)

    companion object {
        fun clear() {
            StringValue.clear()
            ArrayValue.clear()
            ClassValue.allClasses.clear()
            StructValue.clear()
        }
    }
}

class IntValue(val value: Int, type:Type) : Value(type) {
    override fun toString(): String = "IntValue:$value"

    override fun emitRef(sb:StringBuilder) {
        when (type) {
            is TypeShort -> sb.append("dch $value\n")
            is TypeChar -> sb.append("dcb $value\n")
            is TypeReal -> sb.append("dcw $value\n")
            else ->  sb.append("dcw $value\n")
        }
    }
}

class LongValue(val value: Long, type:Type) : Value(type) {
    override fun toString(): String = "LongValue:$value"

    @OptIn(ExperimentalStdlibApi::class)
    override fun emitRef(sb:StringBuilder) {
        val low = (value and 0xFFFFFFFF).toHexString()
        val high = ((value ushr 32) and 0xFFFFFFFF).toHexString()
        sb.append("dcw 0x$low, 0x$high\n")
    }
}


class StringValue private constructor(val value: String, val index:Int) : Value(TypeString) {

    override fun toString(): String = "STRING$index"

    fun emit(sb:StringBuilder) {
        val comment = value.take(min(value.length, 20)).replace("\n", "")
        sb.append("dcw ${value.length}\n")
        sb.append("$this: # $comment\n")
        for (c in value.chunked(4)) {
            val data = c[0].code +
                    (if (c.length > 1) (c[1].code shl 8) else 0) +
                    (if (c.length > 2) (c[2].code shl 16) else 0) +
                    (if (c.length > 3) (c[3].code shl 24) else 0)
            sb.append("dcw $data\n")
        }
        sb.append("\n")
    }

    override fun emitRef(sb: StringBuilder) {
        sb.append("dcw STRING$index\n")
    }

    companion object {
        val allStrings = mutableMapOf<String, StringValue>()

        fun create(value: String): StringValue = allStrings.getOrPut(value) {
            StringValue(value, allStrings.size)
        }

        fun clear() {
            allStrings.clear()
        }
    }
}

class ArrayValue private constructor (val elements: List<Value>, val index:Int, type:Type) : Value(type) {
    override fun toString(): String = "ARRAY$index"

    override fun emitRef(sb: StringBuilder) {
        sb.append("dcw ARRAY$index\n")
    }

    fun emit(sb: StringBuilder) {
        sb.append("dcw ${elements.size}\n")  // Size of the array
        sb.append("ARRAY$index:\n")
        for (element in elements)
            if (element is StructValue)
                element.emit(sb)
            else
                element.emitRef(sb)
        sb.append("\n")
    }

    companion object {
        val allArrays = mutableMapOf<List<Value>, ArrayValue>()

        fun create(elements:List<Value>, type:Type): ArrayValue = allArrays.getOrPut(elements) {
            ArrayValue(elements, allArrays.size, type)
        }

        fun clear() {
            allArrays.clear()
        }
    }
}

class ClassValue private constructor(val klass: TypeClass) : Value(klass) {
    override fun toString(): String = "${klass.name}/DESCRIPTOR"
    val nameValue = StringValue.create(klass.name)

    override fun emitRef(sb: StringBuilder) {
        error("Not supported")
    }

    fun emit(sb: StringBuilder) {
        sb.append("$klass/DESCRIPTOR:\n")
        sb.append("dcw ${klass.instanceSize}\n")  // Size of the class instance
        sb.append("dcw $nameValue\n")  // Class name
        val superClass = klass.superClass?.genericType
        if (superClass == null)
            sb.append("dcw 0\n")  // No superclass
        else
            sb.append("dcw ${superClass.name}/DESCRIPTOR\n")  // Superclass name
        for (virtualFunc in klass.virtualFunctions) {
            sb.append("dcw /${virtualFunc.name}\n")  // Virtual function names
        }
        sb.append("\n")
    }

    companion object {
        val allClasses = mutableListOf<ClassValue>()

        fun create(klass: TypeClass): ClassValue {
            val ret = ClassValue(klass)
            allClasses += ret
            return ret
        }
    }
}

class FunctionValue private constructor(val func:FunctionInstance, type:Type) : Value(type) {
    override fun toString(): String = "/${func.name}"

    override fun emitRef(sb: StringBuilder) {
        error("Not supported")
    }

    companion object {
        val allFunctionValue = mutableMapOf<FunctionInstance, FunctionValue>()

        fun create(func: FunctionInstance, type:Type): FunctionValue =
            allFunctionValue.getOrPut(func) { FunctionValue(func,type) }
    }
}

class StructValue private constructor(klass: TypeStruct, val fields: List<Value>, val index:Int) : Value(klass) {
    var alreadyEmitted = false
    override fun toString(): String = "STRUCT$index"

    override fun emitRef(sb: StringBuilder) {
        sb.append("dcw STRUCT$index\n")
    }

    fun emit(sb: StringBuilder) {
        if (alreadyEmitted) return
        alreadyEmitted = true
        sb.append("STRUCT$index:\n")
        for (field in fields)
            field.emitRef(sb)
        sb.append("\n")
    }

    companion object {
        val allStructs = mutableMapOf<Pair<TypeStruct, List<Value>>, StructValue>()

        fun create(klass: TypeStruct, fields: List<Value>): StructValue =
            allStructs.getOrPut(Pair(klass, fields)) { StructValue(klass, fields, allStructs.size) }

        fun clear() {
            allStructs.clear()
        }
    }
}



fun emitAllValues(sb: StringBuilder) {
    for (str in StringValue.allStrings.values)
        str.emit(sb)
    for (arr in ArrayValue.allArrays.values)
        arr.emit(sb)
    for (cls in ClassValue.allClasses)
        cls.emit(sb)
    for (struct in StructValue.allStructs.values)
        struct.emit(sb)
}
