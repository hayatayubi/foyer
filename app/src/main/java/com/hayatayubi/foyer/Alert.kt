package com.hayatayubi.foyer

import org.json.JSONException
import org.json.JSONObject

enum class Kind { Ring, Motion }

/** Someone is at the door. */
data class Alert(val kind: Kind, val camera: String, val name: String, val test: Boolean) {
    companion object {
        /** Reads one of Ring's push messages. Null if it isn't a ring or motion. */
        fun fromRing(message: String): Alert? = try {
            // Ring packs each part as a string of JSON inside the JSON.
            val parts = JSONObject(message).getJSONObject("data")
            val kind = when (JSONObject(parts.getString("android_config")).getString("category")) {
                "com.ring.pn.live-event.ding" -> Kind.Ring
                "com.ring.pn.live-event.motion" -> Kind.Motion
                else -> null
            }
            val device = JSONObject(parts.getString("data")).getJSONObject("device")
            kind?.let { Alert(it, device.getString("id"), device.getString("name"), test = false) }
        } catch (_: JSONException) {
            null
        }
    }
}
