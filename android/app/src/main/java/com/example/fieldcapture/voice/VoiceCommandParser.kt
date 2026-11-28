package com.example.fieldcapture.voice

import java.util.Locale

enum class VoiceCommandType {
    CAPTURE_NAMEPLATE,
    CAPTURE_DAMAGE,
    ADD_NOTE,
    UNKNOWN
}

data class VoiceCommand(
    val type: VoiceCommandType,
    val rawText: String,
    val room: String? = null,
    val surface: String? = null,
    val note: String? = null,
    val error: String? = null
)

object VoiceCommandParser {

    private val supportedSurfaces = listOf(
        "window frame",
        "door frame",
        "exterior wall",
        "interior wall",
        "floor tiles",
        "wall tiles",
        "countertop",
        "ceiling",
        "drywall",
        "cabinet",
        "window",
        "floor",
        "wall",
        "door",
        "roof",
        "pipe",
        "carpet",
        "sink",
        "tile"
    ).sortedByDescending { it.length }

    fun parse(text: String): VoiceCommand {

        val original = text.trim()

        val normalized = original
            .lowercase(Locale.ROOT)
            .replace(Regex("\\s+"), " ")
            .trimEnd('.', '!', '?')
            .trim()

        if (normalized.isBlank()) {
            return unknown(
                original,
                "No voice command detected"
            )
        }

        // Capture nameplate command
        if (
            normalized == "capture nameplate" ||
            normalized == "capture name plate" ||
            normalized == "capture the nameplate" ||
            normalized == "capture the name plate"
        ) {
            return VoiceCommand(
                type = VoiceCommandType.CAPTURE_NAMEPLATE,
                rawText = original
            )
        }

        // Capture damage command
        if (
            normalized == "capture damage" ||
            normalized.startsWith("capture damage ")
        ) {
            return parseDamage(
                original,
                normalized
            )
        }

        // Inspection note command
        val noteMatch = Regex(
            "^(?:add (?:a )?note|take (?:a )?note|record (?:a )?note|note)\\b\\s*[:,-]?\\s*(.*)$",
            RegexOption.IGNORE_CASE
        ).matchEntire(original)

        if (noteMatch != null) {

            val noteText = noteMatch
                .groupValues[1]
                .trim()

            if (noteText.isBlank()) {
                return unknown(
                    original,
                    "Please provide the inspection note"
                )
            }

            return VoiceCommand(
                type = VoiceCommandType.ADD_NOTE,
                rawText = original,
                note = noteText
            )
        }

        return unknown(
            original,
            "Unsupported command. Say capture nameplate, " +
                "capture damage room surface, or note followed by text."
        )
    }

    private fun parseDamage(
        original: String,
        normalized: String
    ): VoiceCommand {

        val details = normalized
            .removePrefix("capture damage")
            .trim()
            .removePrefix("in the ")
            .removePrefix("in ")
            .removePrefix("the ")
            .trim()

        if (details.isBlank()) {
            return unknown(
                original,
                "Specify a room and surface. " +
                    "For example, capture damage kitchen wall."
            )
        }

        val surface = supportedSurfaces.firstOrNull {
            details == it || details.endsWith(" $it")
        }

        if (surface == null) {
            return unknown(
                original,
                "Surface not recognized. " +
                    "Try wall, floor, ceiling, door or window."
            )
        }

        val room = details
            .removeSuffix(surface)
            .trim()
            .removeSuffix(" on the")
            .removeSuffix(" on")
            .trim()

        if (room.isBlank()) {
            return unknown(
                original,
                "Please specify the room where damage is located"
            )
        }

        return VoiceCommand(
            type = VoiceCommandType.CAPTURE_DAMAGE,
            rawText = original,
            room = room,
            surface = surface
        )
    }

    private fun unknown(
        text: String,
        message: String
    ): VoiceCommand {

        return VoiceCommand(
            type = VoiceCommandType.UNKNOWN,
            rawText = text,
            error = message
        )
    }
}
