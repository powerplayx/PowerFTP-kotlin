package com.powerftp.kotlin.core

/**
 * Adds every visible row between [anchor] and [target] to [checked], matching the
 * desktop Shift+click range behavior. Existing checks outside the range are preserved.
 */
fun checkedRange(
    entries: List<FileEntry>,
    checked: Set<String>,
    anchor: String,
    target: String
): Set<String> {
    val names = entries.map { it.name }
    val start = names.indexOf(anchor)
    val end = names.indexOf(target)
    if (start < 0 || end < 0) return checked + target
    return checked + names.subList(minOf(start, end), maxOf(start, end) + 1)
}
