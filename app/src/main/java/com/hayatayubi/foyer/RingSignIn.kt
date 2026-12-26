package com.hayatayubi.foyer

import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException

/** Swaps a Ring email and password for a token. The password goes to Ring and nowhere else, and isn't kept. */
class RingSignIn(private val client: OkHttpClient, private val oauth: String, private val device: String) {
    sealed interface Result
    data class Done(val signIn: SignIn) : Result
    data class NeedsCode(val fromApp: Boolean) : Result
    data object WrongPassword : Result
    data object WrongCode : Result
    data object TooMany : Result
    data object Offline : Result

    /** Call without a code first. If Ring wants one it sends it, and this is called again with it. */
    fun attempt(email: String, password: String, code: String = ""): Result {
        val form = FormBody.Builder().add("client_id", "ring_official_android").add("scope", "client")
            .add("grant_type", "password").add("username", email).add("password", password).build()
        val request = Request.Builder().url(oauth).post(form).header("User-Agent", Ring.AGENT)
            .header("2fa-support", "true").header("2fa-code", code).header("hardware_id", device).build()
        return try {
            client.newCall(request).execute().use {
                val text = it.body!!.string()
                val answer = try { JSONObject(text) } catch (_: JSONException) { JSONObject() }
                val token = answer.optString("refresh_token")
                when {
                    it.isSuccessful && token.isNotEmpty() -> Done(SignIn(token, device))
                    it.code == 412 -> NeedsCode(fromApp = answer.optString("tsv_state") == "totp")
                    it.code == 400 && text.contains("verification", ignoreCase = true) -> WrongCode
                    it.code == 429 -> TooMany
                    it.code in 400..403 -> WrongPassword
                    else -> Offline
                }
            }
        } catch (_: IOException) {
            Offline
        }
    }
}
