lateinit var currentFunc : Function
private var breakStack = mutableListOf<Label>()
private var continueStack = mutableListOf<Label>()

// ======================================================================
//                         Expressions
// ======================================================================

fun TctExpr.codeGenRvalue() : Reg {
    return when (this) {
        is TctVariable -> currentFunc.getReg(sym)

        is TctConstant -> {
            when (value) {
                is IntValue -> currentFunc.addLdImm(value.value)
                is StringValue -> currentFunc.addLea(value)
                is ArrayValue -> currentFunc.addLea(value)
                is ClassValue -> currentFunc.addLea(value)
                is FunctionValue -> currentFunc.addLea(value)
                is LongValue -> currentFunc.addLdImm64(value.value)
                is StructValue -> currentFunc.addLea(value)
            }
        }

        is TctBinaryExpr -> {
            val regLhs = lhs.codeGenRvalue()
            val regRhs = rhs.codeGenRvalue()
            currentFunc.addAlu(op, regLhs, regRhs)
        }

        is TctFpuExpr -> {
            val regLhs = lhs.codeGenRvalue()
            val regRhs = rhs.codeGenRvalue()
            currentFunc.addFpu(op, regLhs, regRhs)
        }

        is TctLongExpr -> {
            codeGenLongOp(op, lhs, rhs)
        }

        is TctIntToRealExpr -> {
            val reg = expr.codeGenRvalue()
            currentFunc.addFpu(FpuOp.ITOF_F, zeroReg, reg)
        }

        is TctIntToLongExpr -> {
            val reg = expr.codeGenRvalue()
            val signBit = currentFunc.addAlu(BinOp.ASR_I, reg, 31) // Shift sign bit to all bits
            currentFunc.newCompoundReg(listOf(reg, signBit))
        }

        is TctLongToIntExpr -> {
            val reg = expr.codeGenRvalue()
            require(reg is CompoundReg)
            currentFunc.addCopy(reg.regs[0])  // Just return the low 32 bits
        }

        is TctCallExpr -> {
            val argRegs = args.map { it.codeGenRvalue() }
            val thisArgReg = thisArg?.codeGenRvalue()
            genCall(func, thisArgReg, argRegs,null)
        }

        is TctErrorExpr -> { zeroReg }  // Dummy return value

        is TctFunctionName -> {
            val value = FunctionValue.create(sym.overloads[0], type)
            currentFunc.addLea(value)
        }

        is TctReturnExpr -> {
            if (expr==null) {
                // Do nothing
            } else if (currentFunc.returnDestAddr!=null) {
                // Aggregate return value - store into caller-allocated memory
                expr.codeGenAggregateRvalue(currentFunc.returnDestAddr!!)
            } else {
                val retReg = expr.codeGenRvalue()
                currentFunc.prog.addMov(currentFunc.returnRegister, retReg)
            }

            currentFunc.addJump(currentFunc.endLabel)
            return zeroReg  // Dummy return value
        }

        is TctTypeName -> error("Type name found when expecting rvalue")

        is TctIndexExpr -> {
            val arrayReg = array.codeGenRvalue()
            val indexReg = index.codeGenRvalue()
            val size = type.getSize()
            if (size == 0)
                Log.error(location, "Cannot index into type '${array.type}'")
            val bounds = if (array.type is TypeInlineArray)
                currentFunc.addLdImm(array.type.size)
            else
                currentFunc.addLoad(arrayReg, lengthSymbol)
            val scaled = if (array.type is TypePointer)
                currentFunc.addAlu(BinOp.MUL_I, indexReg, size)
            else
                currentFunc.addIndex(size, indexReg, bounds)
            val addr = currentFunc.addAlu(BinOp.ADD_I, arrayReg, scaled)

            // Return address for aggregates, or the value for scalars
            if (type is TypeStruct)
                addr
            else
                currentFunc.addLoad(size, addr, 0)
        }

        is TctMemberExpr -> {
            val objectReg = objectExpr.codeGenRvalue()

            // If it's an inline array, just do pointer arithmetic to get the address of the first element
            if (member.type is TypeInlineArray || member.type is TypeStruct)
                return currentFunc.addAlu(BinOp.ADD_I, objectReg, member.offset)

            val size = member.type.getSize()
            if (size == 0)
                Log.error(location, "Cannot access member '${member.name}' of type '${objectExpr.type}'")
            currentFunc.addLoad(objectReg, member)
        }

        is TctNewArrayExpr -> {
            allocateArray(size, elementType, arena, clearMem, lambda)
        }

        is TctNewArrayLiteralExpr -> {
            val elementType = (type as TypeArray).elementType
            val sizeExpr = TctConstant(location, IntValue(elements.size, TypeInt))
            val ret = allocateArray(sizeExpr, elementType, arena, false, null)
            val elementSize = elementType.getSize()
            for(index in elements.indices)
                if (elementType.isAggregate()) {
                    val addr = currentFunc.addAlu(BinOp.ADD_I, ret, index * elementSize)
                    elements[index].codeGenAggregateRvalue(addr)
                } else
                    currentFunc.addStore(elementSize, elements[index].codeGenRvalue(), ret, index*elementSize)
            ret
        }

        is TctAndExpr -> {
            val result = currentFunc.newUserTemp()
            val labelEnd = currentFunc.newLabel()

            val lhsReg = lhs.codeGenRvalue()
            currentFunc.addMov(result, lhsReg)
            currentFunc.addBranch(BinOp.EQ_I, result, zeroReg, labelEnd)

            val rhsReg = rhs.codeGenRvalue()
            currentFunc.addMov(result, rhsReg)
            currentFunc.addLabel(labelEnd)
            result
        }

        is TctOrExpr -> {
            val result = currentFunc.newUserTemp()
            val labelEnd = currentFunc.newLabel()

            val lhsReg = lhs.codeGenRvalue()
            currentFunc.addMov(result, lhsReg)
            currentFunc.addBranch(BinOp.NE_I, result, zeroReg, labelEnd)

            val rhsReg = rhs.codeGenRvalue()
            currentFunc.addMov(result, rhsReg)
            currentFunc.addLabel(labelEnd)
            result
        }

        is TctNotExpr -> {
            val reg = expr.codeGenRvalue()
            currentFunc.addAlu(BinOp.LTU_I, reg, 1) // Unsigned less than 1 gives 0 for false, 1 for true
        }

        is TctBreakExpr -> {
            currentFunc.addJump(breakStack.last())
            zeroReg  // Dummy return value
        }
        is TctContinueExpr -> {
            currentFunc.addJump(continueStack.last())
            zeroReg
        }

        is TctIntCompareExpr -> {
            val lhsReg = lhs.codeGenRvalue()
            val rhsReg = rhs.codeGenRvalue()
            currentFunc.addAlu(op, lhsReg, rhsReg)
        }

        is TctLongCompareExpr -> {
            codeGenLongCompare(op, lhs, rhs)
        }

        is TctNegateExpr -> {
            val reg = expr.codeGenRvalue()
            currentFunc.addAlu(BinOp.SUB_I, zeroReg, reg)
        }

        is TctLambdaExpr -> TODO()
        is TctRangeExpr -> TODO()

        is TctStringCompareExpr -> {
            val lhsReg = lhs.codeGenRvalue()
            val rhsReg = rhs.codeGenRvalue()
            val args = listOf(lhsReg, rhsReg)
            when(op) {
                BinOp.EQ_I -> {
                    currentFunc.addCall(Stdlib.strequal, args)
                }
                BinOp.NE_I -> {
                    val tmp = currentFunc.addCall(Stdlib.strequal, args)
                    currentFunc.addAlu(BinOp.LTU_I, tmp, 1) // Not equal if result is 0
                }
                BinOp.LT_I, BinOp.LE_I, BinOp.GT_I, BinOp.GE_I -> {
                    val tmp = currentFunc.addCall(Stdlib.strcmp, args)
                    currentFunc.addAlu(op, tmp, zeroReg) // Compare result with 0
                }
                else -> error("Invalid string comparison operator '$op'")
            }
        }

        is TctNewClassExpr -> {
            // Allocate memory for the new object
            val ret = when(arena) {
                Arena.HEAP -> {
                    val desc = currentFunc.addLea(klass.descriptor)
                    currentFunc.addCall(Stdlib.mallocObject, listOf(desc))
                }
                else -> TODO()
            }

            // Initialize the object with the constructor
            val argRegs = args.map { it.codeGenRvalue() }
            currentFunc.addCall(klass.constructor.function, listOf(ret)+argRegs)
            ret
        }

        is TctNullAssertExpr -> {
            expr.codeGenRvalue()
            // TODO - add null check code
        }

        is TctMethodRefExpr -> {
            Log.error(location, "Method references not supported yet")
            zeroReg
        }

        is TctIsExpr ->
            TODO()

        is TctAsExpr -> {
            val reg = expr.codeGenRvalue()
            if (type is TypeEnum) {
                // Do a range check when casting to an enum. We can use the INDEX instruction (normally used for array
                // bounds checks) to check if the value is within the range of enum values.
                val enumSizeReg = currentFunc.addLdImm(type.entries.size)
                currentFunc.addIndex(1, reg, enumSizeReg)
            } else {
                // For other casts simply copy the value to the result register
                currentFunc.addCopy(reg)
            }
        }

        is TctEnumEntryExpr -> {
            val objReg = expr.codeGenRvalue()       // Evaluate the expression as an Int
            val enum = (expr.type as TypeEnum)
            val arrayReg = currentFunc.addLea(enum.values[field]!!)
            val size = field.type.getSize()
            val indexReg = currentFunc.addAlu(BinOp.MUL_I, objReg, size) // Scale by size of each entry
            val addrReg = currentFunc.addAlu(BinOp.ADD_I, arrayReg, indexReg)
            currentFunc.addLoad(size, addrReg, 0)
        }

        is TctMakeErrableExpr -> {
            val valueReg = expr.codeGenRvalue()
            val typeReg = currentFunc.addLdImm(typeIndex)
            currentFunc.newCompoundReg(listOf(typeReg, valueReg))
        }

        is TctIsErrableTypeExpr -> TODO()

        is TctExtractCompoundExpr -> {
            val reg = expr.codeGenRvalue()
            require(reg is CompoundReg)
            reg.regs[index]
        }

        is TctTryExpr -> {
            require (expr.type is TypeErrable)
            val reg = expr.codeGenRvalue()
            require(reg is CompoundReg)
            currentFunc.addBranch(BinOp.NE_I, reg.regs[0], zeroReg, currentFunc.exitLabel)
            reg.regs[1]
        }

        is TctVarargExpr -> {
            val ret = currentFunc.stackAlloc(4*exprs.size+4, 4)      // +4 for the length field
            val sizeReg = currentFunc.addLdImm(exprs.size)
            currentFunc.addStore(sizeReg, ret, lengthSymbol)
            for(i in exprs.indices) {
                val v = exprs[i].codeGenRvalue()
                if (v is CompoundReg)
                    Log.error(exprs[i].location, "Tuple, Long or Errable types are not supported in vararg expressions")
                currentFunc.addStore(4, v, ret, i*4)
            }
            ret
        }

        is TctMakeTupleExpr -> {
            val regs = elements.map { it.codeGenRvalue() }
            currentFunc.newCompoundReg(regs)
        }

        is TctNewInlineArrayExpr ->
            if (initializers!=null)
                allocateInlineArray(initializers, type as TypeInlineArray)
            else
                allocateInlineArray(false, lambda, type as TypeInlineArray)

        is TctAbortExpr -> {
            val codeReg = abortCode.codeGenRvalue()
            currentFunc.addCall(Stdlib.abort, listOf(codeReg, cpuRegs[30]))  // Pass return address as second argument for better error messages
            zeroReg
        }

        is TctGlobalVarExpr -> {
            if (type is TypeInlineArray)
                // For inline arrays we want to return the address of the array, not load the first element
                currentFunc.addAlu(BinOp.ADD_I, cpuRegs[29], sym.offset)
            else
                currentFunc.addLoad(sym.type.getSize(), cpuRegs[29], sym.offset)
        }

        is TctIndirectCallExpr -> {
            val argRegs = args.map{it.codeGenRvalue()}
            val func = func.codeGenRvalue()
            val dest = currentFunc.newTemp()
            currentFunc.addInstr( InstrIndCall(func, dest, argRegs, type))
            dest
        }

        is TctIfExpr -> {
            val resultReg = currentFunc.newUserTemp()
            val trueLabel = currentFunc.newLabel()
            val falseLabel = currentFunc.newLabel()
            val endLabel = currentFunc.newLabel()
            cond.codeGenBool(trueLabel, falseLabel)
            currentFunc.addLabel(trueLabel)
            val trueReg = trueExpr.codeGenRvalue()
            currentFunc.addMov(resultReg, trueReg)
            currentFunc.addJump(endLabel)
            currentFunc.addLabel(falseLabel)
            val falseReg = falseExpr.codeGenRvalue()
            currentFunc.addMov(resultReg, falseReg)
            currentFunc.addLabel(endLabel)
            resultReg
        }

        is TctRealToIntExpr -> {
            val reg = expr.codeGenRvalue()
            currentFunc.addFpu(FpuOp.FTOI_F, zeroReg, reg)
        }

        is TctRealCompareExpr -> {
            val lhsReg = lhs.codeGenRvalue()
            val rhsReg = rhs.codeGenRvalue()
            val cmp = currentFunc.addFpu(FpuOp.CMP_F, lhsReg, rhsReg)
            when(op) {
                BinOp.EQ_I -> currentFunc.addAlu(BinOp.LTU_I, zeroReg, cmp)
                BinOp.NE_I -> cmp
                BinOp.LT_I -> currentFunc.addAlu(BinOp.LT_I, cmp, zeroReg)
                BinOp.GT_I -> currentFunc.addAlu(BinOp.GT_I, cmp, zeroReg)
                BinOp.LE_I -> currentFunc.addAlu(BinOp.LE_I, cmp, zeroReg)
                BinOp.GE_I -> currentFunc.addAlu(BinOp.GE_I, cmp, zeroReg)
                else -> TODO() // Log.error(location, "Invalid real comparison operator '$op'")
            }
        }

        is TctMakeStructExpr -> {
            val addr = currentFunc.stackAlloc(type.getSize(),0)
            codeGenAggregateRvalue(addr)
            addr
        }

        is TctStackVariable -> currentFunc.addAlu(BinOp.ADD_I, cpuRegs[31], sym.offset)
    }
}

private fun allocateArray(sizeExpr:TctExpr, elementType:Type, arena:Arena, initialize:Boolean, lambda:TctLambdaExpr?) : Reg {
    val elementSize = elementType.getSize()
    val sizeReg = sizeExpr.codeGenRvalue()
    val ret = when(arena) {
        Arena.HEAP -> {
            val tmp = currentFunc.addLdImm(elementSize)
            currentFunc.addCall(Stdlib.mallocArray, listOf(sizeReg, tmp))
        }
//        Arena.STACK -> {
//            require(sizeExpr is TctConstant && sizeExpr.value is IntValue) {
//                "Stack allocation requires a constant size"
//            }
//            val sizeInt = sizeExpr.value.value
//            val ret = currentFunc.stackAlloc(sizeInt*elementSize+4, 4) // +4 for the length field
//            currentFunc.addStore(sizeReg, ret, lengthSymbol)
//            ret
//        }
        Arena.CONST -> TODO()
    }

    if (initialize) {
        val sizeInBytes = currentFunc.addAlu(BinOp.MUL_I, sizeReg, elementSize)
        currentFunc.addCall(Stdlib.bzero, listOf(ret, sizeInBytes))
    }

    if (lambda != null) {
        val itReg = currentFunc.getReg(lambda.itSym)
        val ptrReg = currentFunc.newUserTemp()
        val startLabel = currentFunc.newLabel()
        val condLabel = currentFunc.newLabel()
        currentFunc.addMov(ptrReg, ret)
        currentFunc.addMov(itReg, zeroReg)
        currentFunc.addJump(condLabel)
        currentFunc.addLabel(startLabel)
        val v = lambda.expr.codeGenRvalue()
        currentFunc.addStore(elementSize, v, ptrReg, 0)
        val ptrNext = currentFunc.addAlu(BinOp.ADD_I, ptrReg, elementSize)
        currentFunc.addMov(ptrReg, ptrNext)
        val itNext = currentFunc.addAlu(BinOp.ADD_I, itReg, 1)
        currentFunc.addMov(itReg, itNext)
        currentFunc.addLabel(condLabel)
        currentFunc.addBranch(BinOp.LT_I, itReg, sizeReg, startLabel)
    }
    return ret
}

private fun allocateInlineArray(initialize:Boolean, lambda:TctLambdaExpr?, type:TypeInlineArray) : Reg {
    val size = type.getSize()
    val ret = currentFunc.stackAlloc(size, 0)

    if (initialize) {
        val sizeReg = currentFunc.addLdImm(size)
        currentFunc.addCall(Stdlib.bzero, listOf(ret,sizeReg))
    }

    if (lambda != null) {
        val itReg = currentFunc.getReg(lambda.itSym)
        val ptrReg = currentFunc.newUserTemp()
        val startLabel = currentFunc.newLabel()
        val condLabel = currentFunc.newLabel()
        val sizeReg = currentFunc.addLdImm(type.size)
        val elementSize = type.elementType.getSize()
        currentFunc.addMov(ptrReg, ret)
        currentFunc.addMov(itReg, zeroReg)
        currentFunc.addJump(condLabel)
        currentFunc.addLabel(startLabel)
        val v = lambda.expr.codeGenRvalue()
        currentFunc.addStore(elementSize, v, ptrReg, 0)
        val ptrNext = currentFunc.addAlu(BinOp.ADD_I, ptrReg, elementSize)
        currentFunc.addMov(ptrReg, ptrNext)
        val itNext = currentFunc.addAlu(BinOp.ADD_I, itReg, 1)
        currentFunc.addMov(itReg, itNext)
        currentFunc.addLabel(condLabel)
        currentFunc.addBranch(BinOp.LT_I, itReg, sizeReg, startLabel)
    }
    return ret
}

private fun allocateInlineArray(initializers:List<TctExpr>, type:TypeInlineArray) : Reg {
    val size = type.getSize()
    val ret = currentFunc.stackAlloc(size, 0)

    for(i in initializers.indices) {
        val v = initializers[i].codeGenRvalue()
        val elementSize = type.elementType.getSize()
        currentFunc.addStore(elementSize, v, ret, i*elementSize)
    }
    return ret
}




fun TctExpr.codeGenBool(trueLabel: Label, falseLabel: Label) {
    when (this) {
        is TctIntCompareExpr -> {
            val lhsReg = lhs.codeGenRvalue()
            val rhsReg = rhs.codeGenRvalue()
            currentFunc.addBranch(op, lhsReg, rhsReg, trueLabel)
            currentFunc.addJump(falseLabel)
        }

        is TctStringCompareExpr -> {
            val lhsReg = lhs.codeGenRvalue()
            val rhsReg = rhs.codeGenRvalue()
            val args = listOf(lhsReg, rhsReg)
            when(op) {
                BinOp.EQ_I -> {
                    val tmp = currentFunc.addCall(Stdlib.strequal, args)
                    currentFunc.addBranch(BinOp.NE_I, tmp, zeroReg, trueLabel)
                    currentFunc.addJump(falseLabel)
                }
                BinOp.NE_I -> {
                    val tmp = currentFunc.addCall(Stdlib.strequal, args)
                    currentFunc.addBranch(BinOp.EQ_I, tmp, zeroReg, trueLabel)
                    currentFunc.addJump(falseLabel)
                }
                BinOp.LT_I, BinOp.LE_I, BinOp.GT_I, BinOp.GE_I -> {
                    val tmp = currentFunc.addCall(Stdlib.strcmp, args)
                    currentFunc.addBranch(op, tmp, zeroReg, trueLabel)
                    currentFunc.addJump(falseLabel)
                }
                else -> Log.error(location, "Invalid string comparison operator '$op'")
            }
        }

        is TctRealCompareExpr -> {
            val lhsReg = lhs.codeGenRvalue()
            val rhsReg = rhs.codeGenRvalue()
            val cmp = currentFunc.addFpu(FpuOp.CMP_F, lhsReg, rhsReg)
            when(op) {
                BinOp.EQ_I -> currentFunc.addBranch(BinOp.EQ_I, cmp, zeroReg, trueLabel)
                BinOp.NE_I -> currentFunc.addBranch(BinOp.NE_I, cmp, zeroReg, trueLabel)
                BinOp.LT_I -> currentFunc.addBranch(BinOp.LT_I, cmp, zeroReg, trueLabel)
                BinOp.GT_I -> currentFunc.addBranch(BinOp.GT_I, cmp, zeroReg, trueLabel)
                BinOp.LE_I -> currentFunc.addBranch(BinOp.LE_I, cmp, zeroReg, trueLabel)
                BinOp.GE_I -> currentFunc.addBranch(BinOp.GE_I, cmp, zeroReg, trueLabel)
                else -> Log.error(location, "Invalid real comparison operator '$op'")
            }
            currentFunc.addJump(falseLabel)
        }

        is TctNotExpr -> {
            expr.codeGenBool(falseLabel, trueLabel)
        }

        is TctAndExpr -> {
            val labelMid = currentFunc.newLabel()
            lhs.codeGenBool(labelMid, falseLabel)
            currentFunc.addLabel(labelMid)
            rhs.codeGenBool(trueLabel, falseLabel)
        }

        is TctOrExpr -> {
            val labelMid = currentFunc.newLabel()
            lhs.codeGenBool(trueLabel, labelMid)
            currentFunc.addLabel(labelMid)
            rhs.codeGenBool(trueLabel, falseLabel)
        }

        is TctIsExpr -> {
            val reg = expr.codeGenRvalue()
            if (expr.type is TypeNullable)
                currentFunc.addBranch(BinOp.EQ_I, reg, zeroReg, falseLabel)
            val typeRReg = currentFunc.addLea(typeExpr.genericType.descriptor)

            // Get the type field of the object. Need to copy it to a user reg to keep things SSA
            val tmpReg = currentFunc.newUserTemp()
            val typeLReg = currentFunc.addLoad(4, reg, -4)   // object's descriptor
            currentFunc.addMov(tmpReg, typeLReg)

            // Loop through the parent chain
            val loopLabel = currentFunc.newLabel()
            currentFunc.addLabel(loopLabel)
            currentFunc.addBranch(BinOp.EQ_I, tmpReg, typeRReg, trueLabel)
            val parent = currentFunc.addLoad(4, tmpReg, 8)   // offset 4 = parent
            currentFunc.addMov(tmpReg, parent)
            currentFunc.addBranch(BinOp.NE_I, tmpReg, zeroReg, loopLabel)
            currentFunc.addJump(falseLabel)
        }

        is TctIsErrableTypeExpr -> {
            val reg = expr.codeGenRvalue()
            require(reg is CompoundReg)
            if (this.typeIndex==0) {
                currentFunc.addBranch(BinOp.EQ_I, reg.regs[0], zeroReg, trueLabel)
                currentFunc.addJump(falseLabel)
            } else {
                currentFunc.addBranch(BinOp.NE_I, reg.regs[0], zeroReg, trueLabel)
                currentFunc.addJump(falseLabel)
            }
        }

        is TctLongCompareExpr -> {
            val regLhs = lhs.codeGenRvalue()
            val regRhs = rhs.codeGenRvalue()
            require (regLhs is CompoundReg)
            require (regRhs is CompoundReg)

            when(op) {
                BinOp.EQ_I -> {
                    currentFunc.addBranch(BinOp.NE_I, regLhs.regs[0], regRhs.regs[0], falseLabel)
                    currentFunc.addBranch(BinOp.NE_I, regLhs.regs[1], regRhs.regs[1], falseLabel)
                    currentFunc.addJump(trueLabel)
                }
                BinOp.NE_I -> {
                    currentFunc.addBranch(BinOp.NE_I, regLhs.regs[0], regRhs.regs[0], trueLabel)
                    currentFunc.addBranch(BinOp.NE_I, regLhs.regs[1], regRhs.regs[1], trueLabel)
                    currentFunc.addJump(falseLabel)
                }
                BinOp.LT_I, BinOp.LE_I, BinOp.GT_I, BinOp.GE_I -> {
                    TODO("Long comparison operators other than == and != not implemented yet")
                }
                else -> error("Unsupported long comparison operator $op")
            }
        }

        else -> {
            val reg = codeGenRvalue()
            currentFunc.addBranch(BinOp.EQ_I, reg, zeroReg, falseLabel)
            currentFunc.addJump(trueLabel)
        }
    }
}

fun TctExpr.codeGenLvalue(value:Reg, op:TokenKind) {
    if (value is CompoundReg && op!=TokenKind.EQ)
        error("Cannot use compound assignment operator '$op' with union types")

    when(this) {
        is TctVariable -> {
            val dest = currentFunc.getReg(sym)
            if (value is CompoundReg && dest is CompoundReg) {
                assert(dest.regs.size == value.regs.size)
                for(i in dest.regs.indices)
                    currentFunc.addMov(dest.regs[i], value.regs[i])
            } else if (value is CompoundReg)
                error("Cannot assign union value to non-union variable '${sym.name}'")
            else if (dest is CompoundReg)
                error("Cannot assign non-union value to union variable '${sym.name}'")
            else {
                val newValue = if (op==TokenKind.EQ) value else applyCompoundOp(op, dest, value)
                currentFunc.addMov(dest, newValue)
            }
        }

        is TctIndexExpr -> {
            val arrayReg = array.codeGenRvalue()
            val indexReg = index.codeGenRvalue()
            val size = type.getSize()
            if (size == 0)
                Log.error(location, "Cannot index into type '${array.type}'")
            val bounds = if (array.type is TypeInlineArray)
                currentFunc.addLdImm(array.type.size)
            else if (array.type is TypePointer)
                currentFunc.addLdImm(0x7FFFFFFF) // Arbitrary large value - we can't do bounds checking on pointers
            else
                currentFunc.addLoad(arrayReg, lengthSymbol)
            val scaled = currentFunc.addIndex(size, indexReg, bounds)
            val addr = currentFunc.addAlu(BinOp.ADD_I, arrayReg, scaled)
            if (value is CompoundReg) {
                for(i in value.regs.indices)
                    currentFunc.addStore(4, value.regs[i], addr, i*4)
            } else {
                val newValue = if (op==TokenKind.EQ) value else applyCompoundOp(op, currentFunc.addLoad(size, addr, 0), value)
                currentFunc.addStore(size, newValue, addr, 0)
            }
        }

        is TctMemberExpr -> {
            val objectReg = objectExpr.codeGenRvalue()
            val size = member.type.getSize()
            if (size == 0)
                Log.error(location, "Cannot access member '${member.name}' of type '${objectExpr.type}'")
            if (value is CompoundReg) {
                for(i in value.regs.indices)
                    currentFunc.addStore(4, value.regs[i],objectReg, member.offset+4*i)
            } else {
                val newValue = if (op==TokenKind.EQ) value else applyCompoundOp(op, currentFunc.addLoad(objectReg, member), value)
                currentFunc.addStore(newValue, objectReg, member)
            }
        }

        is TctGlobalVarExpr -> {
            if (value is CompoundReg)
                error("Cannot assign union value to global variable '${sym.name}'")
            val newValue = if (op==TokenKind.EQ) value else
                applyCompoundOp(op, currentFunc.addLoad(sym.type.getSize(), cpuRegs[29], sym.offset), value)
            currentFunc.addStore(sym.type.getSize(), newValue, cpuRegs[29], sym.offset)
        }

        else ->
            error("Not an lvalue ${this.javaClass}")
    }
}

fun applyCompoundOp(op:TokenKind, reg1:Reg, reg2:Reg) : Reg {
    return when(op) {
        TokenKind.PLUSEQ -> currentFunc.addAlu(BinOp.ADD_I, reg1, reg2)
        TokenKind.MINUSEQ -> currentFunc.addAlu(BinOp.SUB_I, reg1, reg2)
        else -> error("Invalid compound assignment operator '$op'")
    }
}

fun genCall(func:Function, thisArg:Reg?, args: List<Reg>, destReg:Reg?) : Reg {
    assert(args.size == func.parameters.size)
    if (thisArg==null && func.thisSymbol!=null)
        error("Function '${func.name}' requires 'this' argument but none was provided")

    // Copy arguments into CPU registers and call the function
    val argRegs = mutableListOf<Reg>()
    if (func.thisSymbol!=null)
        argRegs += thisArg!!
    for (arg in args)
        argRegs += arg
    if (destReg!=null)
        argRegs += destReg

    val ret = if (func.syscallNumber!=-1) {
        val tmp = currentFunc.newTemp()
        currentFunc.addInstr(InstrSyscall(func.syscallNumber, tmp, argRegs))
        tmp
    } else if (func.virtualFunctionNumber==-1)
        currentFunc.addCall(func, argRegs)
    else
        currentFunc.addVCall(func, argRegs)

    return ret
}


// ======================================================================
//                         Statements
// ======================================================================

fun TctStmt.codeGenStmt() {
    if (genDebug && this !is TctFile && this !is TctTop && this !is TctFunctionDefStmt && this !is TctEmptyStmt
        && location !== nullLocation) {
        val last = currentFunc.prog.lastOrNull()
        if (!(last is InstrLineNo && last.fileName == location.filename && last.lineNo == location.firstLine))
            currentFunc.addLineInfo(location.filename, location.firstLine)
    }
    when (this) {
        is TctFile -> {
            for(stmt in body)
                stmt.codeGenStmt()
        }

        is TctFunctionDefStmt -> {
            // Create a new function and save the old one
            val oldFunc = currentFunc
            currentFunc = function
            currentFunc.addInstr(InstrStart())

            // Create registers for parameters
            for(param in currentFunc.parameters)
                currentFunc.getReg(param)

            // Generate code for the function body
            for(stmt in body)
                stmt.codeGenStmt()
            // Finish the function and restore the old one
            currentFunc.addLabel(currentFunc.endLabel)
            if (currentFunc.returnType is TypeStruct)
                // Struct returns are handled by having the caller allocate memory and pass a pointer to it
                // So we don't need to return anything - just jump back to the caller
                currentFunc.addInstr(InstrEnd(zeroReg))
            else
                currentFunc.addInstr(InstrEnd(currentFunc.returnRegister))
            currentFunc = oldFunc
        }

        is TctTop -> {
            // Generate code for the top level statements

            for (stmt in body)
                stmt.codeGenStmt()
            currentFunc.addInstr(InstrEnd(zeroReg))
        }

        is TctEmptyStmt -> {}

        is TctExpressionStmt -> {
            expr.codeGenRvalue()
        }

        is TctVarDeclStmt -> {
            val regInit = initializer?.codeGenRvalue()
            when(sym) {
                is VarSymbol ->{
                    if (regInit is CompoundReg) {
                        val dest = currentFunc.getReg(sym)
                        require(dest is CompoundReg)
                        assert(dest.regs.size == regInit.regs.size)
                        for (i in dest.regs.indices)
                            currentFunc.addMov(dest.regs[i], regInit.regs[i])
                    } else if (regInit != null)
                        currentFunc.addMov(currentFunc.getReg(sym), regInit)
                }

                is GlobalVarSymbol -> {
                    if (regInit is CompoundReg)
                        error("Cannot initialize global variable '${sym.name}' with union type")
                    else if (regInit != null)
                        currentFunc.addStore(sym.type.getSize(), regInit, cpuRegs[29], sym.offset)
                }

                else -> error("Invalid symbol type in variable declaration: ${sym.javaClass}")
            }
        }

        is TctDestructuringDeclStmt -> {
            val regInit = initializer.codeGenRvalue()
            require(regInit is CompoundReg)
            require(syms.size == regInit.regs.size)
            for(i in syms.indices)
                currentFunc.addMov(currentFunc.getReg(syms[i]), regInit.regs[i])
        }


        is TctWhileStmt -> {
            val startLabel = currentFunc.newLabel()
            val endLabel = currentFunc.newLabel()
            val condLabel = currentFunc.newLabel()
            continueStack.add(condLabel)
            breakStack.add(endLabel)
            currentFunc.addJump(condLabel)
            currentFunc.addLabel(startLabel)
            for(stmt in body)
                stmt.codeGenStmt()
            currentFunc.addLabel(condLabel)
            condition.codeGenBool(startLabel, endLabel)
            currentFunc.addLabel(endLabel)
            continueStack.removeAt(continueStack.lastIndex)
            breakStack.removeAt(breakStack.lastIndex)
        }

        is TctRepeatStmt -> {
            val startLabel = currentFunc.newLabel()
            val endLabel = currentFunc.newLabel()
            val condLabel = currentFunc.newLabel()
            continueStack.add(startLabel)
            breakStack.add(endLabel)
            currentFunc.addLabel(startLabel)
            for(stmt in body)
                stmt.codeGenStmt()
            currentFunc.addLabel(condLabel)
            condition.codeGenBool(endLabel, startLabel)
            currentFunc.addLabel(endLabel)
            continueStack.removeAt(continueStack.lastIndex)
            breakStack.removeAt(breakStack.lastIndex)
        }

        is TctAssignStmt -> {
            val rhsReg = rhs.codeGenRvalue()
            if (lhs is TctMakeTupleExpr) {
                require(rhsReg is CompoundReg)
                require(lhs.elements.size == rhsReg.regs.size)
                for(i in lhs.elements.indices)
                    lhs.elements[i].codeGenLvalue(rhsReg.regs[i], op)
            } else
                lhs.codeGenLvalue(rhsReg, op)
        }

        is TctAssignAggregateStmt -> {
            val lhsAddr = lhs.codeGenAggregateLvalue()
            rhs.codeGenAggregateRvalue(lhsAddr)
        }

        is TctIfClause -> TODO()
        is TctIfStmt -> {
            val clauseLabels = body.associateWith{currentFunc.newLabel()}  // Labels for each clause
            val endLabel = currentFunc.newLabel()
            var nextCond = currentFunc.newLabel()
            // Generate code for the conditions
            for (clause in body.filterIsInstance<TctIfClause>()) {
                val clauseLabel = clauseLabels.getValue(clause)
                if (clause.condition == null)
                    currentFunc.addJump(clauseLabel)
                else
                    clause.condition.codeGenBool(clauseLabel, nextCond)
                currentFunc.addLabel(nextCond)
                nextCond = currentFunc.newLabel()
            }
            currentFunc.addJump(endLabel)

            // Generate code for the body of each clause
            for (clause in body) {
                currentFunc.addLabel(clauseLabels.getValue(clause))
                for (stmt in (clause as TctIfClause).body)
                    stmt.codeGenStmt()
                currentFunc.addJump(endLabel)
            }
            currentFunc.addLabel(endLabel)
        }

        is TctForRangeStmt -> {
            val labelStart = currentFunc.newLabel()
            val labelEnd = currentFunc.newLabel()
            val labelCond = currentFunc.newLabel()
            val labelCont = currentFunc.newLabel()
            val endReg = range.end.codeGenRvalue()
            val symReg = currentFunc.getReg(index)
            val startReg = range.start.codeGenRvalue()
            continueStack.add(labelCont)
            breakStack.add(labelEnd)
            currentFunc.addMov(symReg, startReg)
            currentFunc.addJump(labelCond)
            currentFunc.addLabel(labelStart)
            for (stmt in body)
                stmt.codeGenStmt()
            currentFunc.addLabel(labelCont)
            val inc = when (range.op) {
                BinOp.LT_I, BinOp.LE_I  -> 1
                else -> -1
            }
            val nextReg = currentFunc.addAlu(BinOp.ADD_I, symReg, inc)
            currentFunc.addMov(symReg, nextReg)
            currentFunc.addLabel(labelCond)
            currentFunc.addBranch(range.op, symReg, endReg, labelStart)
            currentFunc.addLabel(labelEnd)
            continueStack.removeAt(continueStack.lastIndex)
            breakStack.removeAt(breakStack.lastIndex)
        }

        is TctForArrayStmt -> {
            val labelStart = currentFunc.newLabel()
            val labelEnd = currentFunc.newLabel()
            val labelCond = currentFunc.newLabel()
            val labelCont = currentFunc.newLabel()
            val arrayStart = array.codeGenRvalue()
            val arraySize = if (array.type is TypeInlineArray)
                currentFunc.addLdImm(array.type.size)
            else
                currentFunc.addLoad(arrayStart,lengthSymbol)
            val elementSize = when(array.type) {
                is TypeInlineArray -> array.type.elementType.getSize()
                is TypeArray -> array.type.elementType.getSize()
                is TypeString -> 1
                else -> error("Cannot determine element type")
            }
            val sizeInBytes = currentFunc.addAlu(BinOp.MUL_I, arraySize, elementSize)
            val endReg = currentFunc.addAlu(BinOp.ADD_I, arrayStart, sizeInBytes)
            val ptrReg = currentFunc.newUserTemp()
            currentFunc.addMov(ptrReg, arrayStart)
            val symReg = currentFunc.getReg(index)
            continueStack.add(labelCont)
            breakStack.add(labelEnd)
            currentFunc.addJump(labelCond)
            currentFunc.addLabel(labelStart)
            val v = if (index.type.isAggregate()) ptrReg else currentFunc.addLoad(elementSize, ptrReg, 0)
            currentFunc.addMov(symReg, v)
            for (stmt in body)
                stmt.codeGenStmt()
            currentFunc.addLabel(labelCont)
            val nextPtr = currentFunc.addAlu(BinOp.ADD_I, ptrReg, elementSize)
            currentFunc.addMov(ptrReg, nextPtr)
            currentFunc.addLabel(labelCond)
            currentFunc.addBranch(BinOp.LT_I, ptrReg, endReg, labelStart)
            currentFunc.addLabel(labelEnd)
            continueStack.removeAt(continueStack.lastIndex)
            breakStack.removeAt(breakStack.lastIndex)
        }

        is TctForIterableStmt ->  {
            require(iterable.type is TypeClassInstance)
            val instance = iterable.codeGenRvalue()

            val labelStart = currentFunc.newLabel()
            val labelEnd = currentFunc.newLabel()
            val labelCond = currentFunc.newLabel()
            val labelCont = currentFunc.newLabel()
            val index = currentFunc.newUserTemp()
            currentFunc.addMov(index, zeroReg)
            val lengthReg = currentFunc.addLoad(instance, lengthSym)
            val symReg = currentFunc.getReg(this.loopVar)
            continueStack.add(labelCont)
            breakStack.add(labelEnd)
            currentFunc.addJump(labelCond)
            currentFunc.addLabel(labelStart)
            // call get method
            val v = currentFunc.addCall(getMethod.function, listOf(instance, index))
            currentFunc.addMov(symReg, v)
            for (stmt in body)
                stmt.codeGenStmt()
            currentFunc.addLabel(labelCont)
            val incIndex = currentFunc.addAlu(BinOp.ADD_I, index, 1)
            currentFunc.addMov(index, incIndex)
            currentFunc.addLabel(labelCond)
            currentFunc.addBranch(BinOp.LT_I, index, lengthReg, labelStart)
            currentFunc.addLabel(labelEnd)
            continueStack.removeAt(continueStack.lastIndex)
            breakStack.removeAt(breakStack.lastIndex)
        }

        is TctClassDefStmt -> {
            // Create a new function and save the old one
            val oldFunc = currentFunc
            currentFunc = klass.constructor.function
            currentFunc.addInstr(InstrStart())
            val thisReg = currentFunc.getReg(currentFunc.thisSymbol!!)

            // Generate code for the function body
            for(init in this.initializers) {
                val reg = init.value.codeGenRvalue()
                val fieldReg = init.field
                if (fieldReg!=null)
                    if (fieldReg.type is TypeStruct)
                        genMemCopy(currentFunc.addAlu(BinOp.ADD_I, thisReg, fieldReg.offset), reg, fieldReg.type.getSize())
                    else
                        currentFunc.addStore(reg, thisReg, fieldReg)
            }
            // Finish the function and restore the old one
            currentFunc.addLabel(currentFunc.endLabel)
            currentFunc.addInstr(InstrEnd(zeroReg))
            currentFunc = oldFunc

            // Look for any methods
            for (stmt in methods)
                stmt.codeGenStmt()
        }

        is TctFreeStmt -> {
            val reg = expr.codeGenRvalue()
            val label = currentFunc.newLabel()


            if (expr.type is TypeNullable)
                currentFunc.addBranch(BinOp.EQ_I, reg, zeroReg, label)

            // Call the destructor if there is one
            val tt = if (expr.type is TypeNullable) expr.type.elementType else expr.type
            if (tt is TypeClassInstance) {
                val destructor = tt.genericType.destructor
                if (destructor!=null)
                    currentFunc.addCall(destructor.function, listOf(reg) )
            }

            currentFunc.addCall(Stdlib.free, listOf(reg))
            currentFunc.addLabel(label)
        }

        is TctWhenCase -> TODO()
        is TctWhenStmt -> {
            val exprReg = expr.codeGenRvalue()
            val cases = body.filterIsInstance<TctWhenCase>()
            val endLabel = currentFunc.newLabel()
            val caseLabels = mutableListOf<Label>()
            var nextLabel = currentFunc.newLabel()

            if (expr.type is TypeString)
                TODO("String 'when' not implemented yet")

            for (case in cases) {
                val caseLabel = currentFunc.newLabel()
                caseLabels += caseLabel
                if (case.matchExprs.isEmpty())
                    currentFunc.addJump(caseLabel)  // 'else' clause
                else for (expr in case.matchExprs) {
                    val matchReg = expr.codeGenRvalue()
                    currentFunc.addBranch(BinOp.EQ_I, exprReg, matchReg, caseLabel)
                }
            }

            currentFunc.addJump(endLabel)
            for ((case,label) in cases.zip(caseLabels)) {
                currentFunc.addLabel(label)
                for(stmt in case.body)
                    stmt.codeGenStmt()
                currentFunc.addJump(endLabel)
            }
            currentFunc.addLabel(endLabel)
        }

        is TctStructVarDeclStmt -> {
            sym.offset = currentFunc.stackAlloc(sym.type.getSize())
            if (initializer!=null) {
                val addrReg = currentFunc.addAlu(BinOp.ADD_I, cpuRegs[31], sym.offset)
                initializer.codeGenAggregateRvalue(addrReg)
            }
        }
    }
}

// ======================================================================
//                          Struct Expressions
// ======================================================================

private fun TctIndexExpr.codeGenIndexAddress() : Reg {
    // Generate the address of an indexed element
    val arrayReg = array.codeGenRvalue()
    val indexReg = index.codeGenRvalue()
    val size = type.getSize()
    val bounds = if (array.type is TypeInlineArray)
        currentFunc.addLdImm(array.type.size)
    else if (array.type is TypePointer)
        currentFunc.addLdImm(0x7FFFFFFF) // Arbitrary large value - we can't do bounds checking on pointers
    else
        currentFunc.addLoad(arrayReg, lengthSymbol)
    val dummy = currentFunc.addIndex(1, indexReg, bounds)   // Check bounds
    val scaled = currentFunc.addAlu(BinOp.MUL_I, dummy, size)
    return currentFunc.addAlu(BinOp.ADD_I, arrayReg, scaled)
}


fun TctExpr.codeGenAggregateRvalue(dest:Reg) {
    // Evaluate an aggregate expression placing the result at address 'dest'
    when(this) {
        is TctMakeStructExpr -> {
            val structType = this.type as TypeStruct
            for(index in fieldValues.indices) {
                val field = structType.fields[index]
                if (field.type.isAggregate()) {
                    val addr = currentFunc.addAlu(BinOp.ADD_I, dest, field.offset)
                    fieldValues[index].codeGenAggregateRvalue(addr)
                } else {
                    val value = fieldValues[index].codeGenRvalue()
                    currentFunc.addStore(value, dest, field)
                }
            }
        }

        is TctStackVariable -> {
            val srcAddr = currentFunc.addAlu(BinOp.ADD_I, cpuRegs[31], sym.offset)
            genMemCopy(dest, srcAddr, type.getSize())
        }

        is TctCallExpr -> {
            val argRegs = args.map { it.codeGenRvalue() }
            val thisArgReg = thisArg?.codeGenRvalue()
            genCall(func, thisArgReg, argRegs,dest)
        }

        is TctIndexExpr -> {
            require(type is TypeStruct)
            val srcAddr = codeGenIndexAddress()
            val size = type.getSize()
            genMemCopy(dest, srcAddr, size)
        }

        is TctMemberExpr -> {
            val objectReg = objectExpr.codeGenRvalue()
            val size = member.type.getSize()
            if (size == 0)
                Log.error(location, "Cannot access member '${member.name}' of type '${objectExpr.type}'")
            val srcAddr = currentFunc.addAlu(BinOp.ADD_I, objectReg, member.offset)
            genMemCopy(dest, srcAddr, size)
        }

        is TctVariable -> {
            require(type.isAggregate())
            val srcReg = currentFunc.getReg(sym)
            genMemCopy(dest, srcReg, type.getSize())
        }

        is TctConstant -> {
            require(type is TypeStruct)
            require(value is StructValue)
            val srcAddr = currentFunc.addLea(value)
            genMemCopy(dest, srcAddr, type.getSize())
        }

        else -> error("$location Cannot use expression of type ${this.javaClass} '${this.type}' as an aggregate")
    }
}

fun TctExpr.codeGenAggregateLvalue() : Reg {
    when(this) {
        is TctStackVariable -> {
            return currentFunc.addAlu(BinOp.ADD_I, cpuRegs[31], sym.offset)
        }

        is TctIndexExpr -> {
            require(type is TypeStruct)
            return codeGenIndexAddress()
        }

        is TctMemberExpr -> {
            val objectReg = objectExpr.codeGenRvalue()
            val size = member.type.getSize()
            if (size == 0)
                Log.error(location, "Cannot access member '${member.name}' of type '${objectExpr.type}'")
            return currentFunc.addAlu(BinOp.ADD_I, objectReg, member.offset)
        }

        else -> error("Cannot use expression of type ${this.javaClass} '${this.type}' as an aggregate at $location" )
    }
}

fun genMemCopy(dest:Reg, src:Reg, size:Int) {
    require(size and 3 == 0) { "memcpy size must be a multiple of 4" }
    for(i in 0 until size step 4) {
        val v = currentFunc.addLoad(4, src, i)
        currentFunc.addStore(4, v, dest, i)
    }
}



// ======================================================================
//                          Top Level
// ======================================================================

fun TctTop.codeGen() {
    currentFunc = this.function     // Create a function to represent top level assignments
    this.codeGenStmt()
}
