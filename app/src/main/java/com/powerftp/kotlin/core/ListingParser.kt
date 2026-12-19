package com.powerftp.kotlin.core

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * Parses the traditional Unix "ls -l" and DOS/IIS directory listing formats returned
 * by FTP servers for LIST. FTP does not define a mandatory listing format.
 */
object ListingParser {
    private val unixWithGroup = Regex(
        """^([-dlbcps])([rwxstST-]{9})([+.@]?)\s+(\d+)\s+(\S+)\s+(\S+)\s+(\d+)\s+([A-Za-z]{3})\s+(\d{1,2})\s+(\d{4}|\d{1,2}:\d{2})\s+(.+)$"""
    )
    private val unixWithoutGroup = Regex(
        """^([-dlbcps])([rwxstST-]{9})([+.@]?)\s+(\d+)\s+(\S+)\s+(\d+)\s+([A-Za-z]{3})\s+(\d{1,2})\s+(\d{4}|\d{1,2}:\d{2})\s+(.+)$"""
    )
    private val dosListing = Regex(
        """^(\d{1,2}[-/]\d{1,2}[-/]\d{2,4})\s+(\d{1,2}:\d{2}(?::\d{2})?\s*(?:[AP]M)?)\s+(<DIR>|\d+)\s+(.+)$""",
        RegexOption.IGNORE_CASE
    )

    private val monthNames = listOf(
        "jan", "feb", "mar", "apr", "may", "jun",
        "jul", "aug", "sep", "oct", "nov", "dec"
    )

    fun parse(listingText: String?): List<FileEntry> {
        if (listingText.isNullOrEmpty()) return emptyList()
        val result = ArrayList<FileEntry>()
        val lines = listingText.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        for (line in lines) {
            tryParseLine(line)?.let { result.add(it) }
        }
        return result
    }

    fun tryParseLine(rawLine: String?): FileEntry? {
        if (rawLine == null) return null
        val line = rawLine.trimEnd('\r', '\n')
        if (line.isEmpty()) return null
        val trimmed = line.trimStart()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("total ", ignoreCase = true)) return null

        unixWithGroup.matchEntire(trimmed)?.let { match ->
            return fromUnix(
                type = match.groupValues[1],
                perms = match.groupValues[2],
                modeSuffix = match.groupValues[3],
                owner = match.groupValues[5],
                sizeText = match.groupValues[7],
                month = match.groupValues[8],
                day = match.groupValues[9],
                whenText = match.groupValues[10],
                rawName = match.groupValues[11]
            )
        }
        unixWithoutGroup.matchEntire(trimmed)?.let { match ->
            return fromUnix(
                type = match.groupValues[1],
                perms = match.groupValues[2],
                modeSuffix = match.groupValues[3],
                owner = match.groupValues[5],
                sizeText = match.groupValues[6],
                month = match.groupValues[7],
                day = match.groupValues[8],
                whenText = match.groupValues[9],
                rawName = match.groupValues[10]
            )
        }
        dosListing.matchEntire(trimmed)?.let { match ->
            var name = match.groupValues[4].trimEnd()
            if (name.isEmpty() || name == "." || name == "..") return null
            val sizeText = match.groupValues[3]
            val isDirectory = sizeText.equals("<DIR>", ignoreCase = true)
            val size = if (isDirectory) 0L else sizeText.toLongOrNull() ?: 0L
            return FileEntry(
                name = name,
                isDirectory = isDirectory,
                size = size,
                modified = parseDosDate(match.groupValues[1], match.groupValues[2]),
                isHidden = name.startsWith(".")
            )
        }
        return null
    }

    private fun fromUnix(
        type: String,
        perms: String,
        modeSuffix: String,
        owner: String,
        sizeText: String,
        month: String,
        day: String,
        whenText: String,
        rawName: String
    ): FileEntry? {
        var name = rawName.trimEnd()
        if (name.isEmpty()) return null
        if (type == "l") {
            val arrow = name.indexOf(" -> ")
            if (arrow > 0) name = name.substring(0, arrow)
        }
        if (name == "." || name == "..") return null
        val isDirectory = type == "d"
        val size = if (isDirectory) 0L else sizeText.toLongOrNull() ?: 0L
        return FileEntry(
            name = name,
            isDirectory = isDirectory,
            size = size,
            modified = parseUnixDate(month, day, whenText),
            permission = type + perms + modeSuffix,
            owner = owner,
            isHidden = name.startsWith(".")
        )
    }

    private fun parseUnixDate(monthText: String, dayText: String, whenText: String): Long {
        return try {
            val month = monthNames.indexOf(monthText.lowercase(Locale.US)) + 1
            val day = dayText.toInt()
            if (month !in 1..12 || day !in 1..31) return 0
            val now = Calendar.getInstance()
            if (whenText.contains(':')) {
                val parts = whenText.split(':')
                val hour = parts[0].toInt()
                val minute = parts[1].toInt()
                if (hour !in 0..23 || minute !in 0..59) return 0
                var year = now.get(Calendar.YEAR)
                var calendar = Calendar.getInstance().apply {
                    isLenient = false
                    clear()
                    set(year, month - 1, day, hour, minute, 0)
                }
                var candidate = calendar.timeInMillis
                if (candidate > now.timeInMillis + 24L * 60 * 60 * 1000) {
                    year -= 1
                    calendar = Calendar.getInstance().apply {
                        isLenient = false
                        clear()
                        set(year, month - 1, day, hour, minute, 0)
                    }
                    candidate = calendar.timeInMillis
                }
                candidate
            } else {
                val year = whenText.toInt()
                val calendar = Calendar.getInstance().apply {
                    isLenient = false
                    clear()
                    set(year, month - 1, day, 0, 0, 0)
                }
                calendar.timeInMillis
            }
        } catch (_: Exception) {
            0L
        }
    }

    private fun parseDosDate(dateText: String, timeText: String): Long {
        return try {
            val separator = if (dateText.contains('/')) '/' else '-'
            val dateParts = dateText.split(separator)
            if (dateParts.size != 3) return 0L
            var month = dateParts[0].toInt()
            var day = dateParts[1].toInt()
            var year = dateParts[2].toInt()
            if (year < 100) year += if (year < 70) 2000 else 1900

            // IIS occasionally emits "03:04PM" without a space before the meridiem.
            var normalizedTime = timeText.trim().uppercase(Locale.US).replace(".", "")
            if ((normalizedTime.endsWith("AM") || normalizedTime.endsWith("PM")) &&
                normalizedTime.length > 2 && normalizedTime[normalizedTime.length - 3] != ' '
            ) {
                normalizedTime = normalizedTime.dropLast(2) + " " + normalizedTime.takeLast(2)
            }
            val formats = listOf("h:mm a", "hh:mm a", "h:mm:ss a", "hh:mm:ss a", "H:mm", "HH:mm", "H:mm:ss", "HH:mm:ss")
            var parsed: java.util.Date? = null
            for (format in formats) {
                try {
                    val formatter = SimpleDateFormat(format, Locale.US).apply { isLenient = false }
                    parsed = formatter.parse(normalizedTime)
                    if (parsed != null) break
                } catch (_: Exception) {
                }
            }
            if (parsed == null) return 0L
            val time = Calendar.getInstance().apply { time = parsed }
            val calendar = Calendar.getInstance().apply {
                isLenient = false
                clear()
                set(
                    year, month - 1, day,
                    time.get(Calendar.HOUR_OF_DAY), time.get(Calendar.MINUTE), time.get(Calendar.SECOND)
                )
            }
            calendar.timeInMillis
        } catch (_: Exception) {
            0L
        }
    }

    /**
     * Parses an RFC 3659 MLSD listing. The timestamp returned by MLSD is UTC.
     * Returns null when a line is malformed; callers skip such lines.
     */
    fun parseMlsdLine(line: String): FileEntry? {
        val space = line.indexOf(' ')
        if (space <= 0) return null
        val factsText = line.substring(0, space)
        var name = line.substring(space + 1)
        if (name.endsWith("\r")) name = name.dropLast(1)
        if (name.isEmpty() || name == "." || name == "..") return null
        var isDirectory = false
        var skip = false
        var size = 0L
        var modified = 0L
        var modeText = ""
        var ownerName = ""
        var ownerId = ""
        for (fact in factsText.split(';')) {
            val eq = fact.indexOf('=')
            if (eq <= 0) continue
            val key = fact.substring(0, eq).lowercase(Locale.US)
            val value = fact.substring(eq + 1)
            when (key) {
                "type" -> when (value.lowercase(Locale.US)) {
                    "dir" -> isDirectory = true
                    "file" -> isDirectory = false
                    "cdir", "pdir" -> skip = true
                    else -> skip = true
                }
                "size" -> size = value.toLongOrNull() ?: 0L
                "modify" -> modified = parseMlsdTime(value)
                "unix.mode" -> modeText = value
                "unix.owner" -> ownerName = value
                "unix.uid" -> ownerId = value
            }
        }
        if (skip) return null
        return FileEntry(
            name = name,
            isDirectory = isDirectory,
            size = if (isDirectory) 0L else size,
            modified = modified,
            permission = formatUnixMode(modeText, isDirectory),
            owner = ownerName.ifBlank { ownerId },
            isHidden = name.startsWith(".")
        )
    }

    private fun formatUnixMode(modeText: String, isDirectory: Boolean): String {
        val trimmed = modeText.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.length == 10 && trimmed[0] in "-dlbcps") return trimmed
        val compact = trimmed.trimStart('0').ifEmpty { "0" }
        val digits = if (compact.length > 4) compact.takeLast(4) else compact.padStart(4, '0')
        if (digits.length != 4 || digits.any { it !in '0'..'7' }) return ""
        val special = digits[0] - '0'
        val ownerBits = digits[1] - '0'
        val groupBits = digits[2] - '0'
        val otherBits = digits[3] - '0'
        fun triplet(bits: Int, specialSet: Boolean, specialOn: Char, specialOff: Char): String {
            val builder = StringBuilder(3)
            builder.append(if (bits and 4 != 0) 'r' else '-')
            builder.append(if (bits and 2 != 0) 'w' else '-')
            builder.append(
                when {
                    specialSet -> if (bits and 1 != 0) specialOn else specialOff
                    bits and 1 != 0 -> 'x'
                    else -> '-'
                }
            )
            return builder.toString()
        }
        return buildString {
            append(if (isDirectory) 'd' else '-')
            append(triplet(ownerBits, special and 4 != 0, 's', 'S'))
            append(triplet(groupBits, special and 2 != 0, 's', 'S'))
            append(triplet(otherBits, special and 1 != 0, 't', 'T'))
        }
    }

    fun parseMlsd(text: String?): List<FileEntry> {
        if (text.isNullOrEmpty()) return emptyList()
        val result = ArrayList<FileEntry>()
        for (line in text.replace("\r\n", "\n").replace('\r', '\n').split('\n')) {
            if (line.isBlank()) continue
            try {
                parseMlsdLine(line)?.let { result.add(it) }
            } catch (_: Exception) {
            }
        }
        return result
    }

    private fun parseMlsdTime(value: String): Long {
        return try {
            val digits = value.take(14)
            if (digits.length < 14) return 0L
            val formatter = SimpleDateFormat("yyyyMMddHHmmss", Locale.US).apply {
                isLenient = false
                timeZone = TimeZone.getTimeZone("UTC")
            }
            formatter.parse(digits)?.time ?: 0L
        } catch (_: Exception) {
            0L
        }
    }
}
