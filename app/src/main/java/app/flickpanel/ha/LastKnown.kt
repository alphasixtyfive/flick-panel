package app.flickpanel.ha

import org.json.JSONObject

// Never retain arbitrary attributes, helper text, locations or viewer content for offline display.
internal fun Map<String, Entity>.offlineReadings(): Map<String, Entity> = buildMap {
    for ((id, entity) in this@offlineReadings) {
        if (id != entity.id || !entity.available) continue
        val attributes = JSONObject()
        val state = when (entity.domain) {
            "sensor", "number", "input_number" -> {
                if (entity.numberValue == null) continue
                if (entity.unit.length <= 16) attributes.put("unit_of_measurement", entity.unit)
                entity.state
            }
            "light", "switch", "fan", "input_boolean" -> {
                if (entity.state != "on" && entity.state != "off") continue
                if (entity.domain == "light") {
                    val brightness = entity.attributes.optInt("brightness", -1)
                    if (brightness in 0..255) attributes.put("brightness", brightness)
                }
                entity.fanSpeed?.let { attributes.put("percentage", it) }
                entity.state
            }
            "cover" -> entity.state.takeIf { it == "open" || it == "closed" } ?: continue
            "climate" -> {
                val current = entity.attributes.optDouble("current_temperature")
                if (!current.isFinite()) continue
                attributes.put("current_temperature", current)
                current.toString()
            }
            else -> continue
        }
        attributes.put("friendly_name", entity.name)
        put(id, Entity(id, state, attributes))
    }
}
