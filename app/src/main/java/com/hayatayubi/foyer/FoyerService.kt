package com.hayatayubi.foyer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import okhttp3.OkHttpClient
import org.json.JSONException
import java.io.IOException
import java.util.Calendar
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/** What the settings screen shows. Only touched on the main thread. */
object Status {
    var signedOut = false
    var connected = false
    var doorbells = emptyList<Doorbell>()
    var lastRing = 0L
    var onChange: (() -> Unit)? = null

    fun update(change: Status.() -> Unit) {
        change()
        onChange?.invoke()
    }
}

/** Runs quietly in the background, waiting for the doorbell. */
class FoyerService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadScheduledExecutor()
    private val client by lazy { OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build() }
    private lateinit var store: Store
    private lateinit var at: Addresses
    private val ring by lazy { Ring(store, client, at) }
    private lateinit var popup: Popup

    // These three belong to the worker thread.
    private var link: PushLink? = null
    private var next: ScheduledFuture<*>? = null
    private var toldRingAt = 0L

    override fun onCreate() {
        super.onCreate()
        // Android closes the app if this is late, and the TV is slow just after a restart. So it's first.
        startForeground(1, notification())
        store = Store(this)
        at = addresses(this)
        popup = Popup(this, Overlay(this), at.wakeLimitMs) { RingCall(this, ring, client, at) }
        registerReceiver(screenOn, IntentFilter(Intent.ACTION_SCREEN_ON))
        getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(network)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == TEST) test() else worker.execute(::connect)
        return START_STICKY
    }

    override fun onDestroy() {
        popup.dismiss()
        unregisterReceiver(screenOn)
        getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(network)
        worker.execute { link?.stop() }
        worker.shutdown()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?) = null

    /** Signs in, finds the doorbells and has Ring send their alerts here. Runs again twice a day. */
    private fun connect() {
        next?.cancel(false)
        var wait = TWICE_A_DAY_MS
        try {
            val doorbells = ring.doorbells()
            val push = store.push ?: at.register(client).also { store.push = it }
            ring.sendAlertsTo(push.token, doorbells)
            toldRingAt = SystemClock.elapsedRealtime()
            if (link == null) {
                link = PushLink(push, at.push, onMessage = ::heard, onConnected = { up -> main.post { Status.update { connected = up } } }).also { it.start() }
            }
            main.post { Status.update { signedOut = false; this.doorbells = doorbells } }
            Log.i(TAG, "Watching ${doorbells.size} doorbell(s)")
        } catch (e: SignedOut) {
            Log.w(TAG, "Signed out")
            link?.stop()
            link = null
            main.post { Status.update { signedOut = true; connected = false } }
            return // Only a new sign-in helps, and that starts this again.
        } catch (e: IOException) {
            Log.w(TAG, "Couldn't reach Ring: $e")
            wait = RETRY_MS
        } catch (e: JSONException) {
            Log.w(TAG, "Ring said something unexpected: $e")
            wait = RETRY_MS
        }
        next = worker.schedule(::connect, wait, TimeUnit.MILLISECONDS)
    }

    private fun refresh() {
        worker.execute {
            if (toldRingAt == 0L || SystemClock.elapsedRealtime() - toldRingAt > TWICE_A_DAY_MS) connect()
            link?.reconnect()
        }
    }

    private fun heard(message: String) {
        val alert = Alert.fromRing(message) ?: return
        main.post {
            Log.i(TAG, "${alert.name}: ${alert.kind}")
            if (Status.doorbells.none { it.id == alert.camera }) return@post
            if (alert.kind == Kind.Ring) Status.update { lastRing = System.currentTimeMillis() }
            val now = Calendar.getInstance().run { get(Calendar.HOUR_OF_DAY) * 60 + get(Calendar.MINUTE) }
            if (store.options.wants(alert, now)) show(alert)
        }
    }

    private fun test() {
        val bell = Status.doorbells.firstOrNull() ?: return
        show(Alert(Kind.Ring, bell.id, bell.name, test = true))
    }

    private fun show(alert: Alert) {
        if (!getSystemService(PowerManager::class.java).isInteractive) return
        if (!canPopUp(this)) return Unit.also { Log.w(TAG, "Not allowed to show pop-ups") }
        popup.show(alert, store.options)
    }

    private val screenOn = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = refresh()
    }

    private val network = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = refresh()
    }

    private fun notification(): Notification {
        val channel = NotificationChannel("running", "Foyer is on", NotificationManager.IMPORTANCE_MIN)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        return Notification.Builder(this, channel.id).setSmallIcon(R.drawable.mark).setContentTitle("Waiting for the doorbell").build()
    }

    companion object {
        private const val TAG = "Foyer"
        private const val TEST = "test"
        private const val RETRY_MS = 60_000L
        private const val TWICE_A_DAY_MS = 12 * 60 * 60_000L

        fun start(context: Context) {
            context.startForegroundService(Intent(context, FoyerService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, FoyerService::class.java))
        }

        fun test(context: Context) {
            context.startForegroundService(Intent(context, FoyerService::class.java).setAction(TEST))
        }
    }
}
