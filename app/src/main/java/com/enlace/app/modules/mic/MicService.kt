package com.enlace.app.modules.mic

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.service.quicksettings.TileService
import android.widget.Toast
import com.enlace.app.MainActivity
import com.enlace.app.R
import com.enlace.app.Strings
import com.enlace.app.core.Link
import com.enlace.app.core.LinkException
import com.enlace.app.core.Messages
import com.enlace.app.core.Modules
import com.enlace.app.core.Protocol
import kotlin.concurrent.thread

/**
 * Captures the microphone and streams it to the PC while a notification is
 * showing. A foreground service because recording must survive the screen
 * turning off and the app leaving the screen.
 *
 * A dead microphone looks exactly like a working one, so nothing here fails
 * quietly: a dropped connection is retried for half a minute, and if it does
 * not come back the service stops and says so in a notification.
 */
class MicService : Service() {
    enum class State { OFF, CONNECTING, ON }

    companion object {
        private const val RATE = 48000
        private const val FRAME_BYTES = RATE / 25 * 2   // 40 ms of mono 16-bit: every packet wakes the radio
        private const val STALL_MS = 5000L
        private const val MAX_RETRIES = 15
        private const val RETRY_MS = 2000L
        private const val REST_CHECK_MS = 60_000L
        private const val ONGOING = 1
        private const val LOST = 2
        private const val CHANNEL = "mic"
        private const val ACTION_STOP = "com.enlace.app.mic.STOP"

        @Volatile var state = State.OFF
            private set
        private val said = Object()

        /** The last start came to nothing; false if it was turned off by hand meanwhile. */
        @Volatile var failed = false
            private set

        /** Since when it is on ([SystemClock.elapsedRealtime]), and how loud it is now, 0 to 1. */
        @Volatile var since = 0L
            private set
        @Volatile var level = 0f
            private set

        /** On, but no program on the PC is recording from it: nothing is captured or sent meanwhile. */
        @Volatile var resting = false
            private set

        /** The loudness of 16-bit samples, by ear: a whisper shows and a shout does not go over. */
        fun loudness(pcm: ByteArray, length: Int): Float {
            var sum = 0.0
            for (i in 0 until length - 1 step 2) {
                val sample = (pcm[i].toInt() and 0xFF or (pcm[i + 1].toInt() shl 8)) / 32768.0
                sum += sample * sample
            }
            val decibels = 10 * kotlin.math.log10(sum / maxOf(1, length / 2) + 1e-9)
            return ((decibels + 60) / 50).toFloat().coerceIn(0f, 1f)
        }

        /**
         * On its way from this moment: whoever looks at [state] right after must not take it for off. Not with
         * startForegroundService: that one crashes the app if in the end it may not be in the foreground.
         */
        fun start(context: Context) {
            state = State.CONNECTING
            failed = false
            try {
                context.startService(Intent(context, MicService::class.java))
            } catch (e: Exception) {
                state = State.OFF
                throw e
            }
        }

        fun stop(context: Context) {
            context.startService(Intent(context, MicService::class.java).setAction(ACTION_STOP))
        }
    }

    private val main = Handler(Looper.getMainLooper())
    @Volatile private var stopping = false
    @Volatile private var link: Link? = null
    @Volatile private var lastWrite = 0L
    private var worker: Thread? = null
    private var wake: PowerManager.WakeLock? = null
    private val gate = Object()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            shutDown()
            return START_NOT_STICKY
        }
        if (worker != null) return START_NOT_STICKY
        try {
            foreground(Strings.MIC_CONNECTING)
        } catch (e: Exception) {
            // Only an app in sight may turn a microphone on, and it was left at that very moment.
            Toast.makeText(applicationContext, Strings.MIC_FAILED, Toast.LENGTH_SHORT).show()
            shutDown()
            return START_NOT_STICKY
        }
        getSystemService(NotificationManager::class.java).cancel(LOST)
        setState(State.CONNECTING)
        holdLocks()
        worker = thread(name = "enlace-mic") { work() }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopping = true
        synchronized(gate) { gate.notifyAll() }
        link?.close()
        releaseLocks()
        setState(State.OFF)
        super.onDestroy()
    }

    private fun shutDown() {
        stopping = true
        synchronized(gate) { gate.notifyAll() }
        link?.close()          // unblocks a write stuck on a dead network
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    // --- the stream --------------------------------------------------------

    private fun work() {
        var failures = 0
        var fatal: String? = null
        var heard = false  // it was on at some point: worth insisting
        while (!stopping) {
            try {
                stream { failures = 0; heard = true }
            } catch (e: LinkException) {
                if (e.code != LinkException.UNREACHABLE || !heard) { fatal = e.code; break }
            } catch (e: Exception) {
                // Dropped: fall through and try again.
            }
            if (stopping) break
            if (++failures > MAX_RETRIES) { fatal = LinkException.UNREACHABLE; break }
            setState(State.CONNECTING)
            notifyOngoing(Strings.MIC_RECONNECTING)
            try { Thread.sleep(RETRY_MS) } catch (e: InterruptedException) { break }
        }
        if (fatal != null && !stopping) {
            main.post {
                if (stopping) return@post
                // Never on, there is no one to warn later: it was asked for just now, and by someone looking.
                failed = !heard
                if (heard) notifyOver(Strings.MIC_LOST)
                else Toast.makeText(applicationContext,
                    if (fatal == LinkException.UNREACHABLE) Strings.WIDGET_UNREACHABLE else Strings.MIC_FAILED, Toast.LENGTH_SHORT).show()
                shutDown()
            }
        }
    }

    /** One connection: open, announce, record until something breaks or we stop. */
    private fun stream(onStreaming: () -> Unit) {
        val opened = Link.open(this, Modules.names)
        link = opened
        if (stopping) return opened.close()  // turned off meanwhile, when there was no link to close yet
        var record: AudioRecord? = null
        val watchdog = thread(name = "enlace-mic-watchdog") { watch(opened) }
        try {
            if (MicModule.name !in opened.modules) throw LinkException("no_mic_module")
            val reply = opened.request(Messages.micStart(RATE, 1))
            if (reply.type != "started") throw LinkException(reply.header.optString("code", "refused"))
            opened.readTimeout(0)

            val minimum = AudioRecord.getMinBufferSize(
                RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            // The raw microphone on purpose: the phone's voice processing stacked
            // under a browser's own crushes the signal. Whatever records cleans up.
            @Suppress("MissingPermission")
            record = AudioRecord(
                MediaRecorder.AudioSource.MIC, RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(minimum, FRAME_BYTES * 8))
            if (record.state != AudioRecord.STATE_INITIALIZED) throw LinkException("no_microphone")
            record.startRecording()

            resting = false
            setState(State.ON)
            notifyOngoing(Strings.MIC_ON + "  ·  " + opened.pc.name)
            onStreaming()
            thread(name = "enlace-mic-listen") { listen(opened) }

            val header = Messages.micAudio()
            val full = Protocol.head(header, FRAME_BYTES)
            val buffer = ByteArray(FRAME_BYTES)
            while (!stopping) {
                if (resting) {
                    record.stop()
                    rest(opened)
                    if (!stopping) record.startRecording()
                    continue
                }
                val n = record.read(buffer, 0, buffer.size)
                if (n <= 0) throw java.io.IOException("microphone stopped")
                level = loudness(buffer, n)
                lastWrite = System.currentTimeMillis()
                opened.sendRaw(if (n == FRAME_BYTES) full else Protocol.head(header, n), buffer, n)
                lastWrite = 0L
            }
            runCatching { opened.send(Messages.micStop()) }
        } finally {
            lastWrite = 0L
            watchdog.interrupt()
            runCatching { record?.stop() }
            runCatching { record?.release() }
            opened.close()
            link = null
        }
    }

    /** Until the PC wants the sound again. A word now and then, to find out if it is gone. */
    private fun rest(open: Link) = synchronized(gate) {
        while (resting && !stopping) {
            gate.wait(REST_CHECK_MS)
            if (link == null) throw java.io.IOException("the PC hung up")
            if (resting && !stopping) {
                lastWrite = System.currentTimeMillis()
                open.send(Messages.micAudio())
                lastWrite = 0L
            }
        }
    }

    private fun setResting(now: Boolean) {
        synchronized(gate) {
            resting = now
            level = 0f
            gate.notifyAll()
        }
        main.post { MicModule.show(this) }
    }

    /** What the PC says while it listens: that no program is recording, that one is, or that it was enough. */
    private fun listen(open: Link) {
        try {
            while (!stopping) when (open.read().type) {
                "pause" -> setResting(true)
                "resume" -> setResting(false)
                "idle" -> {
                    main.post { if (!stopping) { notifyOver(Strings.MIC_IDLE); shutDown() } }
                    return
                }
            }
        } catch (e: Exception) {
            // It hung up: the capture has to find out, also if it is resting.
            open.close()
            if (link === open) link = null
            synchronized(gate) { gate.notifyAll() }
        }
    }

    /**
     * A write to a PC that vanished blocks for minutes before TCP gives up.
     * Closing the socket from here turns that into an error right away.
     */
    private fun watch(opened: Link) {
        try {
            while (!stopping) {
                Thread.sleep(if (resting) REST_CHECK_MS / 2 else 1000)
                val since = lastWrite
                if (since != 0L && System.currentTimeMillis() - since > STALL_MS) {
                    opened.close()
                    return
                }
            }
        } catch (e: InterruptedException) {
        }
    }

    // --- state, notifications, locks ---------------------------------------

    private fun setState(next: State) {
        synchronized(said) {
            // Turned on and off quickly, the capture may get here after the end: it would stay on, with nothing behind.
            if (stopping && next != State.OFF) return
            if (next == State.ON && state != State.ON) since = SystemClock.elapsedRealtime()
            state = next
        }
        main.post { MicModule.show(this) }
        TileService.requestListeningState(this, ComponentName(this, MicTile::class.java))
    }

    private fun channel() {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, Strings.MIC_CHANNEL, NotificationManager.IMPORTANCE_LOW))
        }
    }

    private fun ongoing(text: String): Notification {
        channel()
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(
            this, 1, Intent(this, MicService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setColor(getColor(R.color.accent))
            .addAction(Notification.Action.Builder(null, Strings.MIC_TURN_OFF, stop).build())
            .build()
    }

    private fun foreground(text: String) {
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(ONGOING, ongoing(text), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(ONGOING, ongoing(text))
        }
    }

    private fun notifyOngoing(text: String) {
        if (stopping) return
        getSystemService(NotificationManager::class.java).notify(ONGOING, ongoing(text))
    }

    private fun notifyOver(text: String) {
        channel()
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        getSystemService(NotificationManager::class.java).notify(
            LOST,
            Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_mic)
                .setContentTitle(text)
                .setContentIntent(open)
                .setAutoCancel(true)
                .build(),
        )
    }

    private fun holdLocks() {
        // Only the processor. The Wi-Fi may doze between packets: this only sends, and sending wakes it.
        wake = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "enlace:mic").apply { acquire() }
    }

    private fun releaseLocks() {
        runCatching { wake?.takeIf { it.isHeld }?.release() }
    }
}
