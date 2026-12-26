package com.hayatayubi.foyer

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException

data class Doorbell(val id: String, val name: String)

/** Ring no longer accepts this sign-in, or there isn't one. */
class SignedOut : IOException("Not signed in to Ring")

/** The few Ring calls the app needs, made the way the open-source ring-client-api makes them. */
class Ring(
    private val store: Store,
    private val client: OkHttpClient,
    private val oauth: String,
    private val api: String,
    private val ticket: String,
) {
    private class Pass(val token: String, val until: Long)

    private var pass: Pass? = null
    private val about = JSONObject().put("api_version", 11).put("device_model", "Foyer on Google TV")

    fun doorbells(): List<Doorbell> {
        val devices = JSONObject(call("GET", api + "ring_devices"))
        return listOf("doorbots", "authorized_doorbots").flatMap { group ->
            val list = devices.optJSONArray(group) ?: JSONArray()
            List(list.length()) { list.getJSONObject(it) }.map { Doorbell(it.getString("id"), it.optString("description", "Front door")) }
        }
    }

    /** Has Ring send alerts for these doorbells to [pushToken]. Ring forgets after about a day, so repeat it. */
    fun sendAlertsTo(pushToken: String, doorbells: List<Doorbell>) {
        val device = store.signIn?.device ?: throw SignedOut()
        call("POST", api + "session", JSONObject().put("device", JSONObject().put("hardware_id", device).put("metadata", about).put("os", "android")))
        val metadata = JSONObject(about.toString()).put("pn_dict_version", "2.0.0").put("pn_service", "fcm")
        call("PATCH", api + "device", JSONObject().put("device", JSONObject().put("metadata", metadata).put("os", "android").put("push_notification_token", pushToken)))
        for (bell in doorbells) {
            call("POST", api + "doorbots/${bell.id}/subscribe")
            call("POST", api + "doorbots/${bell.id}/motions_subscribe")
        }
    }

    /** A one-time pass for a live view. */
    fun ticket(): String = JSONObject(call("POST", ticket)).getString("ticket")

    private fun call(method: String, url: String, body: JSONObject? = null): String {
        repeat(2) { attempt ->
            val token = accessToken()
            val request = Request.Builder().url(url)
                .method(method, if (method == "GET") null else body?.toString().orEmpty().toRequestBody(JSON))
                .header("Authorization", "Bearer $token")
                .header("hardware_id", store.signIn?.device ?: throw SignedOut())
                .header("User-Agent", AGENT)
                .build()
            client.newCall(request).execute().use {
                val text = it.body!!.string()
                if (it.isSuccessful) return text
                if (it.code != 401 || attempt > 0) throw IOException("Ring answered ${it.code} to ${request.url.encodedPath}")
            }
            forget(token)
        }
        throw IOException("Ring refused twice")
    }

    @Synchronized private fun forget(token: String) {
        if (pass?.token == token) pass = null
    }

    @Synchronized private fun accessToken(): String {
        pass?.takeIf { System.currentTimeMillis() < it.until }?.let { return it.token }
        val signIn = store.signIn ?: throw SignedOut()
        val body = JSONObject().put("client_id", "ring_official_android").put("scope", "client")
            .put("grant_type", "refresh_token").put("refresh_token", signIn.token)
        val request = Request.Builder().url(oauth).post(body.toString().toRequestBody(JSON))
            .header("2fa-support", "true").header("hardware_id", signIn.device).header("User-Agent", AGENT).build()
        client.newCall(request).execute().use {
            val answer = try { JSONObject(it.body!!.string()) } catch (_: JSONException) { JSONObject() }
            // Only this answer means the token is dead. Anything else is Ring having a bad moment.
            if (it.code in 400..401 && answer.optString("error") == "invalid_grant") throw SignedOut()
            val next = answer.optString("refresh_token")
            val access = answer.optString("access_token")
            if (!it.isSuccessful || next.isEmpty() || access.isEmpty()) throw IOException("Ring answered ${it.code} to the sign-in")
            // Signing out may have happened while Ring was answering.
            if (store.signIn != signIn) throw SignedOut()
            store.signIn = signIn.copy(token = next)
            pass = Pass(access, System.currentTimeMillis() + (answer.optLong("expires_in", 3600) - 60) * 1000)
            return access
        }
    }

    constructor(store: Store, client: OkHttpClient, at: Addresses) : this(store, client, at.oauth, at.api, at.ticket)

    companion object {
        const val AGENT = "android:com.ringapp"
        private val JSON = "application/json".toMediaType()
    }
}
