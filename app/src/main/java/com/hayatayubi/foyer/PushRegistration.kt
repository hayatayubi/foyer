package com.hayatayubi.foyer

import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.security.SecureRandom
import java.util.TimeZone
import java.util.UUID

/**
 * Gets this TV an address that Ring can push alerts to. Done once, then remembered. The steps are the
 * ones the open-source ring-client-api uses, and the values below are the public ones from Ring's app.
 */
class PushRegistration(private val client: OkHttpClient) {
    fun register(): PushIdentity {
        val keys = PushKeys.create()
        val checkin = Proto.read(post("https://android.clients.google.com/checkin", CHECKIN.toRequestBody("application/x-protobuf".toMediaType())))
        val id = java.lang.Long.toUnsignedString(checkin.long(7) ?: throw IOException("Google gave no device ID"))
        val secret = java.lang.Long.toUnsignedString(checkin.long(8) ?: throw IOException("Google gave no device ID"))

        val address = address(id, secret)

        val install = json(
            "https://firebaseinstallations.googleapis.com/v1/projects/$PROJECT/installations",
            JSONObject().put("appId", APP_ID).put("authVersion", "FIS_v2").put("fid", newInstallId()).put("sdkVersion", "w:0.6.6"),
        )
        val web = JSONObject()
            .put("auth", keys.authSecret)
            .put("endpoint", "https://fcm.googleapis.com/fcm/send/$address")
            .put("p256dh", keys.publicKey)
        val registration = json(
            "https://fcmregistrations.googleapis.com/v1/projects/$PROJECT/registrations",
            JSONObject().put("web", web),
            "x-goog-firebase-installations-auth" to install.getJSONObject("authToken").getString("token"),
        )
        return PushIdentity(id, secret, keys, registration.getString("token"))
    }

    /** Google often says no for the first few seconds of a new device ID's life, so this asks again. */
    private fun address(id: String, secret: String): String {
        val form = FormBody.Builder()
            .add("app", "org.chromium.linux")
            .add("X-subtype", "wp:receiver.push.com#${UUID.randomUUID()}")
            .add("device", id)
            .add("sender", GOOGLE_KEY)
            .build()
        var reply = ""
        for (wait in RETRY_SECONDS) {
            Thread.sleep(wait * 1000L)
            reply = String(post("https://android.clients.google.com/c2dm/register3", form, "Authorization" to "AidLogin $id:$secret"))
            if (reply.startsWith("token=")) return reply.substringAfter('=')
        }
        throw IOException("Google refused to register this TV: $reply")
    }

    private fun json(url: String, body: JSONObject, vararg headers: Pair<String, String>) =
        JSONObject(String(post(url, body.toString().toRequestBody("application/json".toMediaType()), "x-goog-api-key" to API_KEY, *headers)))

    private fun post(url: String, body: okhttp3.RequestBody, vararg headers: Pair<String, String>): ByteArray {
        val request = Request.Builder().url(url).post(body).apply { headers.forEach { (name, value) -> header(name, value) } }.build()
        client.newCall(request).execute().use {
            if (!it.isSuccessful) throw IOException("${request.url.host} answered ${it.code}")
            return it.body!!.bytes()
        }
    }

    private fun newInstallId(): String {
        val bytes = ByteArray(17).also(SecureRandom()::nextBytes)
        bytes[0] = (0x70 or (bytes[0].toInt() and 0x0f)).toByte()
        return bytes.toBase64Url().take(22)
    }

    private companion object {
        val RETRY_SECONDS = listOf(0, 1, 2, 3, 5, 8)
        const val PROJECT = "ring-17770"
        const val APP_ID = "1:876313859327:android:e10ec6ddb3c81f39"
        const val API_KEY = "AIzaSyCv-hdFBmmdBBJadNy-TFwB-xN_H5m3Bk8"
        const val GOOGLE_KEY = "BDOU99-h67HcA6JeFXHbSNMu7e2yNNu3RzoMj8TM4W88jITfq7ZmPvIM1Iv-4_l2LxQcYwhqby2xGpWwzjfAnG4"
        val CHECKIN = Proto.write {
            message(4) {
                int(2, 0)
                int(12, 3)
                message(13) { int(1, 3); text(2, PushLink.CHROME); int(3, 1) }
            }
            text(12, TimeZone.getDefault().id)
            int(14, 3)
            int(20, 0)
            int(22, 0)
        }
    }
}
