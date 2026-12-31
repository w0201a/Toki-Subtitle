package io.github.meiyongai.toki.subtitle.provider

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/** File stems only. Neither the destination nor the media type is configurable here. */
internal object DownloadFileName {
    const val ENABLED = "download_filename_enabled"
    const val RULE = "download_filename_rule"
    const val DEFAULT = "Toki_{date}_{time}_{id}"
    val templates = listOf(DEFAULT, "{type}_{date}_{time}_{id}", "{date}-{type}-{id}",
        "{name}_{id}", "{year}-{month}-{day}_{time}_{type}_{id}", "{type}_{id}")
    private val variable = Regex("""\{(date|time|year|month|day|name|type|id)\}""")
    private val invalid = Regex("""[\\/:"*?<>|\p{Cc}\p{Cf}]""")
    private val reserved = Regex("""(?i)(?:CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])(?:\..*)?""")
    private val extensionPattern = Regex("""(?i)\.(?:mp4|webm|mov|png|jpe?g|gif|webp|heic|avif|bmp)$""")
    fun valid(rule: String): Boolean {
        if (rule.length !in 1..96 || rule != rule.trim() || rule.startsWith('.') || rule.endsWith('.') ||
            invalid.containsMatchIn(rule) || extensionPattern.containsMatchIn(rule)) return false
        return rule.toByteArray().decodeToString() == rule && variable.replace(rule, "").none { it == '{' || it == '}' }
    }

    private fun limited(text: String, budget: Int): String {
        if (text.toByteArray().size <= budget) return text
        var end = 0
        var left = budget
        while (end < text.length) {
            val point = text.codePointAt(end)
            left -= when { point < 128 -> 1; point < 2048 -> 2; point < 65536 -> 3; else -> 4 }
            if (left < 0) break
            end += Character.charCount(point)
        }
        return text.substring(0, end)
    }

    fun render(rule: String, original: String, kind: String, extension: String,
        now: Date = Date(), id: String = UUID.randomUUID().toString().replace("-", "").take(12)): String {
        require(valid(rule) && extension.matches(Regex("[a-z0-9]{2,5}")) &&
            kind in setOf("video", "image", "sticker", "offline", "panorama") && id.matches(Regex("[a-f0-9]{12}")))
        val stamp = SimpleDateFormat("yyyyMMddHHmmss", Locale.ROOT).format(now)
        val source = original.substringAfterLast('/').substringAfterLast('\\').substringBeforeLast('.')
        val name = limited(invalid.replace(source, "_").trim(' ', '.').ifBlank { kind }, 72)
        val stem = variable.replace(rule) {
            when (it.groupValues[1]) {
                "date" -> stamp.take(8)
                "time" -> stamp.takeLast(6)
                "year" -> stamp.take(4)
                "month" -> stamp.substring(4, 6)
                "day" -> stamp.substring(6, 8)
                "name" -> name
                "type" -> kind
                else -> id
            }
        }
        val short = limited(stem, 188).trim(' ', '.').ifBlank { kind }
        val safe = if (reserved.matches(short)) "_$short" else short
        return (if (id in safe) safe else "$safe-$id") + ".$extension"
    }

    fun resolve(snapshot: ConfigSnapshot?, original: String, kind: String, extension: String): String {
        if (snapshot?.boolean(ENABLED) != true) return original
        val rule = snapshot.string(RULE) ?: DEFAULT
        return if (valid(rule)) render(rule, original, kind, extension) else original
    }

    fun allowed(name: String, suffix: String): Boolean =
        name.toByteArray().size in 1..220 && name.endsWith(".$suffix", ignoreCase = true) &&
            !name.startsWith('.') && name == name.trim() && !invalid.containsMatchIn(name) &&
            !reserved.matches(name) && name.length > suffix.length + 1
}
