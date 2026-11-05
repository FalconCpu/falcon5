import java.io.File

private const val listingFileName = "asm.lst"

/**
 * Combine the assembler's address->line map (asm.debug) and label map (asm.labels) with the
 * source files to produce a human readable listing relating addresses to source lines.
 */
fun writeListing() {
    val debugFile = File("asm.debug")
    if (!debugFile.exists()) return

    // Each entry is "<hex address>: <file> <line>"
    class Entry(val addr: Long, val file: String, val line: Int)
    val entries = debugFile.readLines().mapNotNull { text ->
        val m = Regex("""^([0-9a-fA-F]+):\s+"?(.*?)"?\s+(\d+)$""").matchEntire(text.trim()) ?: return@mapNotNull null
        Entry(m.groupValues[1].toLong(16), m.groupValues[2], m.groupValues[3].toInt())
    }.sortedBy { it.addr }

    val labels = File("asm.labels").takeIf { it.exists() }?.readLines()?.mapNotNull { text ->
        val parts = text.trim().split(" ", limit = 2)
        if (parts.size == 2 && parts[1].startsWith("/") && !parts[1].substringAfterLast(')').contains('.'))
            parts[0].trimEnd(':').toLongOrNull(16)?.let { it to parts[1] } else null
    }?.sortedBy { it.first } ?: emptyList()

    val sources = HashMap<String, List<String>>()
    fun sourceLine(file: String, line: Int): String =
        sources.getOrPut(file) { File(file).takeIf { it.exists() }?.readLines() ?: emptyList() }
            .getOrNull(line - 1)?.trim() ?: ""

    val sb = StringBuilder()
    sb.append("# address  file:line  source\n")
    for (e in entries) {
        sb.append("%08x  %s:%d  %s\n".format(e.addr, e.file, e.line, sourceLine(e.file, e.line)))
    }
    File(listingFileName).writeText(sb.toString())
}
