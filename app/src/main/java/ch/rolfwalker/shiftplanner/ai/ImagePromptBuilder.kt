package ch.rolfwalker.shiftplanner.ai

import ch.rolfwalker.shiftplanner.core.Settings
import ch.rolfwalker.shiftplanner.core.ShiftType

/**
 * Builds the short image description (concepts), port of ImagePromptBuilder.swift. On iOS these feed Image Playground
 * and are preferably written by Foundation Models; Android has neither, so only the fixed time-of-day template
 * (as in the PWA) is used. The OpenAI generator uses [OpenAIPromptBuilder] instead.
 */
object ImagePromptBuilder {
    /** Character description after the PWA's "Character Bible": the same woman, round friendly face, clay look. */
    fun styleHints(type: ShiftType): List<String> = listOf(
        "polished 3D clay figure, matte plasticine, soft studio light",
        "the same woman as the reference: round friendly face, full rosy cheeks, wide toothy smile, warm brown almond eyes",
        "golden-brown shoulder-length hair with the ends flicking outward",
        if (type.allDay) "casual relaxed clothes, half body, centered" else "cream blouse and lavender apron, half body, centered",
    )

    fun phrases(type: ShiftType): List<String> = fallback(type, Settings.string(Settings.Key.imageRole) ?: "")

    fun fallback(type: ShiftType, role: String): List<String> {
        val out = mutableListOf<String>()
        if (type.allDay) {
            out += listOf("relaxed woman at home", "cozy living room", "warm leisure light", "casual clothes")
        } else {
            val h = (type.startMinutes ?: (8 * 60)) / 60
            out += when (h) {
                in 5 until 11 -> listOf("breakfast in a bright restaurant", "sunrise light through windows", "coffee and tray", "wide awake smile")
                in 11 until 14 -> listOf("busy lunch dining hall", "bright noon light", "serving a tray", "professional smile")
                in 14 until 18 -> listOf("walking a quiet corridor", "covered meal tray", "soft daylight", "calm expression")
                in 18 until 22 -> listOf("evening tray delivery to a room", "warm amber lamp", "dusk in the window", "kind tired smile")
                else -> listOf("late night last round", "dim corridor, blue moonlight", "stacked empty cups", "sleepy gentle smile")
            }
            out += role.ifEmpty { "wearing a white blouse and colored apron" }
        }
        if (type.sceneDescription.isNotEmpty()) out.add(0, type.sceneDescription)
        return out.take(5)
    }
}
