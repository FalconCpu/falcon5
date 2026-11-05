import kotlin.reflect.KClass
import kotlin.reflect.full.memberProperties

// Define AST nodes
sealed class Ast (val location: Location)

// Expression nodes
sealed class AstExpr(location: Location) : Ast(location)
class AstIntLiteral(location: Location, val value: Int) : AstExpr(location)
class AstShortLiteral(location: Location, val value: Int) : AstExpr(location)
class AstRealLiteral(location: Location, val value: Float) : AstExpr(location)
class AstCharLiteral(location: Location, val value: Int) : AstExpr(location)
class AstStringLiteral(location: Location, val value: String) : AstExpr(location)
class AstLongLiteral(location: Location, val value: Long) : AstExpr(location)
class AstIdentifier(location: Location, val name: String) : AstExpr(location)
class AstBinaryExpr(location: Location, val op: TokenKind, val lhs: AstExpr, val rhs: AstExpr) : AstExpr(location)
class AstCompareExpr(location: Location, val op: TokenKind, val lhs: AstExpr, val rhs: AstExpr) : AstExpr(location)
class AstEqualityExpr(location: Location, val op: TokenKind, val lhs: AstExpr, val rhs: AstExpr) : AstExpr(location)
class AstAndExpr(location: Location, val lhs: AstExpr, val rhs: AstExpr) : AstExpr(location)
class AstOrExpr(location: Location, val lhs: AstExpr, val rhs: AstExpr) : AstExpr(location)
class AstNotExpr(location: Location, val expr: AstExpr) : AstExpr(location)
class AstReturnExpr(location: Location, val expr: AstExpr?) : AstExpr(location)
class AstContinueExpr(location: Location) : AstExpr(location)
class AstBreakExpr(location: Location) : AstExpr(location)
class AstCallExpr(location: Location, val func: AstExpr, val args: List<AstExpr>) : AstExpr(location)
class AstIndexExpr(location: Location, val array: AstExpr, val index: AstExpr) : AstExpr(location)
class AstMemberExpr(location: Location, val objectExpr: AstExpr, val memberName:String) : AstExpr(location)
class AstNewExpr(location: Location, val elementType: AstType, val args:List<AstExpr>, val lambda:AstLambdaExpr?, val arena:Arena) : AstExpr(location)
class AstInlineArrayExpr(location: Location, val elementType: AstType, val size: AstExpr?, val initializers:List<AstExpr>?, val lambda:AstLambdaExpr?) : AstExpr(location)
class AstArrayLiteralExpr(location: Location, val elementType: AstType?, val args:List<AstExpr>, val arena:Arena) : AstExpr(location)
class AstNegateExpr(location: Location, val expr: AstExpr) : AstExpr(location)
class AstRangeExpr(location: Location, val start: AstExpr, val end: AstExpr, val op:TokenKind) : AstExpr(location)
class AstNullAssertExpr(location: Location, val expr: AstExpr) : AstExpr(location)
class AstIsExpr(location: Location, val expr: AstExpr, val typeExpr: AstType) : AstExpr(location)
class AstAsExpr(location: Location, val expr: AstExpr, val typeExpr: AstType) : AstExpr(location)
class AstTryExpr(location: Location, val expr: AstExpr) : AstExpr(location)
class AstMakeTupleExpr(location: Location, val elements: List<AstExpr>) : AstExpr(location)
class AstUnsafeExpr(location: Location, val expr: AstExpr) : AstExpr(location)
class AstAbortExpr(location: Location, val abortCode: AstExpr) : AstExpr(location)
class AstIfExpr(location: Location, val cond:AstExpr, val trueExpr:AstExpr, val falseExpr:AstExpr) : AstExpr(location)

// Statement nodes
sealed class AstStmt(location: Location) : Ast(location)
class AstVarDeclStmt(location: Location, val name: String, val astType:AstType?, val initializer: AstExpr?, val mutable:Boolean) : AstStmt(location)
class AstDestructuringVarDeclStmt(location: Location, val names: List<AstDeclNode>, val initializer: AstExpr, val mutable:Boolean) : AstStmt(location)
class AstEmptyStmt(location: Location) : AstStmt(location)
class AstExpressionStmt(location: Location, val expr: AstExpr) : AstStmt(location)
class AstAssignStmt(location: Location, val op:TokenKind, val lhs: AstExpr, val rhs: AstExpr) : AstStmt(location)
class AstConstDecl(location: Location, val name: String, val astType: AstType?, val value: AstExpr) : AstStmt(location)
class AstFreeStmt(location: Location, val expr: AstExpr) : AstStmt(location)

// Statement Block nodes
sealed class AstBlock(location: Location, val body:List<AstStmt>) : AstStmt(location) {
    var parent: AstBlock? = null
    val symbols = mutableMapOf<String, Symbol>()
}
class AstFunctionDefStmt(
    location: Location,
    val name: String,
    val params: List<AstParameter>,
    val retType: AstType?,
    body: List<AstStmt>,
    val qualifier: TokenKind,
    val syscall : AstIntLiteral? = null
) : AstBlock(location, body) {
    lateinit var function : Function
}

class AstClassDefStmt(
    location: Location,
    val name: String,
    val typeParams: List<AstTypeIdentifier>,
    val astSuperClass: AstType?,
    val constructorParams: List<AstParameter>,
    val superClassArgs: List<AstExpr>,
    body: List<AstStmt>
) : AstBlock(location, body) {
    lateinit var klass: TypeClass
    // Create a dummy AstFunction, to store constructor parameters separately from the class body
    val constructorScope = AstFunctionDefStmt(location,name,emptyList(),null, emptyList(), TokenKind.EOL)
    // Initializers get identified before the main class body is type checked - so we need to store them separately
    val initializers = mutableListOf<TctFieldInitializer>()
}

class AstWhileStmt(location: Location, val condition: AstExpr, body: List<AstStmt>) : AstBlock(location, body)
class AstRepeatStmt(location: Location, val condition: AstExpr, body: List<AstStmt>) : AstBlock(location, body)
class AstIfClause(location:Location, val condition:AstExpr?, body: List<AstStmt>) : AstBlock(location, body)
class AstIfStmt(location:Location, body:List<AstIfClause>) : AstBlock(location, body)
class AstLambdaExpr(location: Location, body: List<AstStmt>) : AstBlock(location, body)
class AstForStmt(location: Location, val indexName: String, val indexType: AstType?, val range: AstExpr, body: List<AstStmt>) : AstBlock(location, body)
class AstWhenStmt(location: Location, val expr: AstExpr, cases: List<AstWhenCase>) : AstBlock(location, cases)
class AstWhenCase(location: Location, val patterns: List<AstExpr>, body:List<AstStmt>) : AstBlock(location, body)
class AstStructDefStmt(location: Location, val name: String, val fields: List<AstParameter>) : AstBlock(location,emptyList())

class AstEnumDefStmt(location: Location, val name: String, val params: List<AstParameter>, val values: List<AstEnumEntry>, body:List<AstStmt>) : AstBlock(location,body) {
    lateinit var enum: TypeEnum
}


class AstFile(location: Location, body: List<AstStmt>) : AstBlock(location, body)
class AstTop(location: Location, body: List<AstStmt>) : AstBlock(location, body)

// Type nodes
sealed class AstType(location:Location) : Ast(location)
class AstArrayType(location: Location, val elementType: AstType) : AstType(location)
class AstPointerType(location: Location, val elementType: AstType) : AstType(location)
class AstNullableType(location: Location, val elementType: AstType) : AstType(location)
class AstErrableType(location: Location, val elementType: AstType) : AstType(location)
class AstTypeIdentifier(location: Location, val name: String) : AstType(location)
class AstGenericType(location: Location, val baseType: AstTypeIdentifier, val typeArgs: List<AstType>) : AstType(location)
class AstTupleType(location: Location, val elementTypes: List<AstType>) : AstType(location)
class AstInlineArrayType(location: Location, val elementType: AstType, val size: AstExpr) : AstType(location)

// Other nodes
class AstParameter(location: Location, val kind:TokenKind, val name: String, val type: AstType) : Ast(location)
class AstEnumEntry(location: Location, val name: String, val args: List<AstExpr>) : Ast(location)
class AstDeclNode(location: Location, val name: String, val type:AstType?) : Ast(location)

enum class Arena {
    HEAP, CONST
}



// Dump AST

fun Ast.dump(sb:StringBuilder, indent: Int) {

    val klass: KClass<out Any> = this::class

    sb.append(". ".repeat(indent))
    sb.append(klass.simpleName)
    val props = klass.memberProperties
    val children = mutableListOf<Ast>()
    for (prop in props.sortedBy { it.name }) {
        val name = prop.name
        if (name=="function") continue
        when(val v = prop.getter.call(this)) {
            is Ast -> children.add(v)
            is Location -> {} // Ignore locations
            is List<*> -> v.filterIsInstance<Ast>().forEach { children.add(it) }
            else -> sb.append(" $name=$v")
        }
    }
    sb.append("\n")
    for(child in children)
        child.dump(sb, indent + 1)
}

fun Ast.dump() : String {
    val sb = StringBuilder()
    dump(sb, 0)
    return sb.toString()
}

fun AstBlock.findEnclosingFunction(): Function? {
    var current: AstBlock? = this
    while (current!= null) {
        if (current is AstFunctionDefStmt) return current.function
        current = current.parent
    }
    return null
}