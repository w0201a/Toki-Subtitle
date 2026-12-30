package io.github.meiyongai.toki.subtitle.model

import io.github.meiyongai.toki.subtitle.provider.ConfigSnapshot

/** Styling is optional in either mode. The master switch never forgets the selected base style. */
internal object SubtitleRenderPolicy {
    fun enabled(settings: ConfigSnapshot) = settings.boolean("subtitle_style_enabled")
    fun tokiBase(settings: ConfigSnapshot) = settings.string("subtitle_render_mode", "custom") == "custom"
    fun custom(settings: ConfigSnapshot) = enabled(settings) && tokiBase(settings)
    private val visualKeys = (SubtitleAppearance.defaults.keys - setOf("subtitle_text_mode", "subtitle_bilingual_order")) +
        setOf("subtitle_size", "subtitle_font", "subtitle_font_asset", "subtitle_weight", "subtitle_color",
            "subtitle_background", "subtitle_background_mode", "subtitle_x", "subtitle_y")

    fun styled(settings: ConfigSnapshot): Boolean = enabled(settings) &&
        (tokiBase(settings) || visualKeys.any { settings.string(it) != null })

    fun master(enabled: Boolean) = mapOf("subtitle_style_enabled" to enabled)

    fun choice(custom: Boolean, enabled: Boolean = custom): Map<String, Any> = mapOf(
        "subtitle_style_enabled" to enabled,
        "subtitle_render_mode" to if (custom) "custom" else "native"
    )

    // A native-looking label can still be positioned by Toki. Drag permission never
    // enables captions or authorizes a translation request on its own.
    fun canDrag(settings: ConfigSnapshot): Boolean =
        (styled(settings) || settings.boolean("video_translate_enabled")) &&
            settings.boolean("subtitle_drag_enabled") &&
            !(settings.boolean("subtitle_lock_x") && settings.boolean("subtitle_lock_y"))

    fun position(settings: ConfigSnapshot, preview: Pair<Float, Float>? = null): Pair<Float, Float> =
        preview ?: (settings.string("subtitle_x", "0")!!.toFloat() to settings.string("subtitle_y", "0")!!.toFloat())

    // A translated cue belongs above the video's text stickers even when movement is disabled.
    // This only chooses a drawing layer for an already eligible cue.
    fun translatedLayer(settings: ConfigSnapshot, translationActive: Boolean): Boolean =
        translationActive && settings.boolean("video_translate_enabled") &&
            settings.string("subtitle_text_mode", "translated") != "original"

    fun positionsNativeCaption(settings: ConfigSnapshot): Boolean {
        if (!settings.boolean("video_translate_enabled")) return false
        if (canDrag(settings)) return true
        val (x, y) = position(settings)
        return x != 0f || y != 0f
    }

    // Styling original captions must not require automatic translation. Host caption visibility
    // and translation consent are independent. An unknown host preference cannot grant access.
    fun timeline(custom: Boolean, hostCaptions: Boolean?, translation: () -> Boolean): Boolean =
        when (hostCaptions) {
            false -> false
            true -> custom || translation()
            null -> translation()
        }
}
