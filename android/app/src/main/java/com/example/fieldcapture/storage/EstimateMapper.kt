
package com.example.fieldcapture.storage

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class EstimateLineItem(
    val code: String,
    val description: String,
    val unit: String,
    val quantity: Double? = null,
    val requiresReview: Boolean = true
) {
    fun toJson(): JSONObject {
        return JSONObject()
            .put("code", code)
            .put("description", description)
            .put("unit", unit)
            .put("quantity", quantity ?: JSONObject.NULL)
            .put("requires_review", requiresReview)
    }
}

object EstimateMapper {

    val catalogue = listOf(
        EstimateLineItem("FC-001", "Wall repainting", "sq ft"),
        EstimateLineItem("FC-002", "Ceiling repainting", "sq ft"),
        EstimateLineItem("FC-003", "Drywall patch repair", "sq ft"),
        EstimateLineItem("FC-004", "Plaster repair", "sq ft"),
        EstimateLineItem("FC-005", "Water damage assessment", "inspection"),
        EstimateLineItem("FC-006", "Moisture remediation assessment", "inspection"),
        EstimateLineItem("FC-007", "Crack repair", "linear ft"),
        EstimateLineItem("FC-008", "Floor tile replacement", "sq ft"),
        EstimateLineItem("FC-009", "Wall tile replacement", "sq ft"),
        EstimateLineItem("FC-010", "Carpet replacement", "sq ft"),
        EstimateLineItem("FC-011", "Door repair", "each"),
        EstimateLineItem("FC-012", "Window repair", "each"),
        EstimateLineItem("FC-013", "Cabinet repair", "each"),
        EstimateLineItem("FC-014", "Plumbing leak inspection", "inspection"),
        EstimateLineItem("FC-015", "Roof damage inspection", "inspection")
    )

    fun mapDamage(
        surface: String,
        damageType: String,
        description: String = ""
    ): List<EstimateLineItem> {

        val normalizedSurface =
            surface.lowercase(Locale.ROOT)

        val damage =
            damageType.lowercase(Locale.ROOT)

        val details =
            description.lowercase(Locale.ROOT)

        val text = "$damage $details"

        val codes = linkedSetOf<String>()

        fun containsAny(vararg keywords: String): Boolean {
            return keywords.any { text.contains(it) }
        }

        val paintDamage = containsAny(
            "peeling paint",
            "paint peeling",
            "chipped paint",
            "flaking paint",
            "discoloration",
            "staining"
        )

        if (paintDamage) {
            when {
                normalizedSurface.contains("ceiling") ->
                    codes.add("FC-002")

                normalizedSurface.contains("wall") ->
                    codes.add("FC-001")
            }
        }

        if (
            normalizedSurface.contains("drywall") &&
            containsAny("hole", "broken", "dent", "crack")
        ) {
            codes.add("FC-003")
        }

        if (containsAny(
                "damaged plaster",
                "broken plaster",
                "chipped plaster",
                "peeling plaster",
                "plaster damage"
            )
        ) {
            codes.add("FC-004")
        }

        if (containsAny(
                "water damage",
                "water stain",
                "water leakage",
                "water leak",
                "water intrusion"
            )
        ) {
            codes.add("FC-005")
        }

        if (containsAny(
                "moisture",
                "dampness",
                "damp patch",
                "suspected mold",
                "mould",
                "mold"
            )
        ) {
            codes.add("FC-006")
        }

        if (containsAny("crack", "fissure")) {
            codes.add("FC-007")
        }

        val physicalDamage = containsAny(
            "crack",
            "broken",
            "chipped",
            "damaged",
            "detached",
            "warped",
            "torn"
        )

        val tileSurface =
            normalizedSurface.contains("tile")

        if (physicalDamage && tileSurface) {
            when {
                normalizedSurface.contains("floor") ->
                    codes.add("FC-008")

                normalizedSurface.contains("wall") ->
                    codes.add("FC-009")
            }
        }

        if (
            normalizedSurface.contains("carpet") &&
            containsAny("torn", "burn", "damaged")
        ) {
            codes.add("FC-010")
        }

        if (physicalDamage) {
            when {
                normalizedSurface.contains("door") ->
                    codes.add("FC-011")

                normalizedSurface.contains("window") ->
                    codes.add("FC-012")

                normalizedSurface.contains("cabinet") ->
                    codes.add("FC-013")
            }
        }

        if (
            (
                normalizedSurface.contains("pipe") ||
                normalizedSurface.contains("sink") ||
                containsAny("plumbing", "pipe leak")
            ) &&
            containsAny("leak", "water damage")
        ) {
            codes.add("FC-014")
        }

        if (
            normalizedSurface.contains("roof") &&
            (
                physicalDamage ||
                containsAny("leak", "water damage")
            )
        ) {
            codes.add("FC-015")
        }

        return codes.mapNotNull { code ->
            catalogue.firstOrNull { it.code == code }
        }
    }

    fun mapExtraction(
        extraction: JSONObject
    ): List<EstimateLineItem> {

        if (!extraction.optBoolean("success", false)) {
            return emptyList()
        }

        if (extraction.optString("capture_type") != "damage") {
            return emptyList()
        }

        val damage = extraction.optJSONObject("damage")
            ?: return emptyList()

        val surface = readField(damage, "surface")
        val damageType = readField(damage, "damage_type")
        val description = readField(damage, "description")

        if (damageType.isBlank()) {
            return emptyList()
        }

        return mapDamage(
            surface = surface,
            damageType = damageType,
            description = description
        )
    }

    fun toJson(
        items: List<EstimateLineItem>
    ): JSONArray {

        val array = JSONArray()

        items.forEach { item ->
            array.put(item.toJson())
        }

        return array
    }

    fun catalogueAsJson(): JSONArray {
        return toJson(catalogue)
    }

    private fun readField(
        parent: JSONObject,
        key: String
    ): String {

        val field = parent.optJSONObject(key)
            ?: return ""

        if (field.isNull("value")) {
            return ""
        }

        return field.optString("value", "").trim()
    }
}
