package scanner.model

/** User-facing numbers are one-based; export keeps source order and removes duplicates. */
fun parsePageSelection(value: String, pageCount: Int): List<Int> {
    require(value.isNotBlank()) { "Enter page numbers, for example 1, 3-5." }
    val selected = mutableSetOf<Int>()
    for (part in value.split(',')) {
        val match = Regex("""\s*(\d+)\s*(?:-\s*(\d+)\s*)?""").matchEntire(part)
            ?: error("Use page numbers or ranges, for example 1, 3-5.")
        val first = match.groupValues[1].toIntOrNull() ?: error("Page number is too large.")
        val last = match.groupValues[2].takeIf { it.isNotEmpty() }?.toIntOrNull()
            ?: if (match.groupValues[2].isEmpty()) first else error("Page number is too large.")
        require(first in 1..pageCount && last in first..pageCount) { "Choose pages from 1 to $pageCount, with ranges in ascending order." }
        selected.addAll((first..last).map { it - 1 })
    }
    return selected.sorted()
}
