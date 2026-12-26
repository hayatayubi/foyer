package com.hayatayubi.foyer

import okhttp3.OkHttpClient
import java.net.Socket

/** Where everything lives. Debug builds can swap these for tools/fake-ring.mjs. */
class Addresses(
    val oauth: String = "https://oauth.ring.com/oauth/token",
    val api: String = "https://api.ring.com/clients_api/",
    val ticket: String = "https://prd-api-us.prd.rings.solutions/api/v1/clap/ticket/request/signalsocket",
    val signal: String = "https://api.prod.signalling.ring.devices.a2z.com/ws",
    val push: () -> Socket = PushLink::connectToGoogle,
    val wakeLimitMs: Long = 25_000,
    val register: (OkHttpClient) -> PushIdentity = { PushRegistration(it).register() },
)
