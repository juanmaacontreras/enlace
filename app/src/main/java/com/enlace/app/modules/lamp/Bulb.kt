package com.enlace.app.modules.lamp

import org.json.JSONObject
import java.io.Closeable
import java.io.DataInputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * One connection to a Tuya bulb over the home Wi-Fi, protocol 3.5: no cloud and no PC.
 * The two sides prove they know the bulb's key, agree on another one for this connection,
 * and then exchange data points ("dps"): 20 switch, 21 mode, 22 brightness, 23 temperature,
 * 24 colour. No Android in it: BulbTest runs it against a fake bulb, and tools/interop.sh
 * against the real one. All calls block; use it off the main thread.
 */
class Bulb private constructor(private val socket: Socket) : Closeable {
    private val input = DataInputStream(socket.inputStream.buffered())
    private lateinit var key: ByteArray
    private var sequence = 1

    /** Everything the bulb says about itself. */
    fun read(): JSONObject {
        send(QUERY, "{}".toByteArray())
        return dps()
    }

    /** Changes some data points. The bulb's answer carries nothing worth reading. */
    fun write(dps: JSONObject, seconds: Long = System.currentTimeMillis() / 1000) {
        val body = """{"protocol":5,"t":$seconds,"data":{"dps":$dps}}"""
        send(CONTROL, VERSION + body.toByteArray())
        while (receive().first != CONTROL) Unit  // the new state may come first
    }

    override fun close() { runCatching { socket.close() } }

    private fun dps(): JSONObject {
        repeat(5) {
            val (command, payload) = receive()
            // An answer is `code {json}`, a report `3.5… {json}`; "json obj data unvalid" has no brace.
            val start = payload.indexOf('{'.code.toByte())
            if (command == QUERY && start >= 0) {
                JSONObject(String(payload, start, payload.size - start)).optJSONObject("dps")?.let { return it }
            }
        }
        throw IOException("the bulb did not say its state")
    }

    private fun send(command: Int, payload: ByteArray) {
        val iv = ByteArray(12).also(random::nextBytes)
        socket.outputStream.write(frame(key, sequence++, command, payload, iv))
        socket.outputStream.flush()
    }

    private fun receive(): Pair<Int, ByteArray> {
        val head = ByteArray(HEAD).also(input::readFully)
        val buffer = ByteBuffer.wrap(head)
        if (buffer.int != PREFIX) throw IOException("not a 3.5 bulb")
        val command = buffer.getInt(10)
        val length = buffer.getInt(14)
        if (length !in 28..4096) throw IOException("bad length")
        val rest = ByteArray(length + 4).also(input::readFully)
        return command to open(key, head, rest)
    }

    private fun agree(secret: ByteArray) {
        key = secret
        val mine = ByteArray(16).also(random::nextBytes)
        send(HELLO, mine)
        val (command, answer) = receive()
        if (command != HELLO_ANSWER) throw IOException("the bulb refused")
        val theirs = theirNonce(secret, mine, answer)
        send(HELLO_DONE, hmac(secret, theirs))
        key = sessionKey(secret, mine, theirs)
    }

    companion object {
        const val PORT = 6668
        private const val PREFIX = 0x6699
        private const val SUFFIX = 0x9966
        private const val HEAD = 18  // prefix, two zero bytes, sequence, command, length
        const val HELLO = 3
        const val HELLO_ANSWER = 4
        const val HELLO_DONE = 5
        const val CONTROL = 0x0d
        const val QUERY = 0x10
        val VERSION = "3.5".toByteArray() + ByteArray(12)
        private val random = SecureRandom()

        /** Throws if there is no bulb there, or if it has another key. */
        fun connect(ip: String, key: String, port: Int = PORT, connectMillis: Int = 1500): Bulb {
            val socket = Socket()
            try {
                socket.connect(InetSocketAddress(ip, port), connectMillis)
                socket.soTimeout = 3000
                socket.tcpNoDelay = true
                return Bulb(socket).apply { agree(key.toByteArray()) }
            } catch (e: Exception) {
                runCatching { socket.close() }
                throw if (e is IOException) e else IOException(e)
            }
        }

        fun frame(key: ByteArray, sequence: Int, command: Int, payload: ByteArray, iv: ByteArray): ByteArray {
            val head = ByteBuffer.allocate(HEAD).putInt(PREFIX).putShort(0).putInt(sequence).putInt(command)
                .putInt(iv.size + payload.size + 16).array()
            return head + iv + gcm(Cipher.ENCRYPT_MODE, key, iv, head, payload) +
                ByteBuffer.allocate(4).putInt(SUFFIX).array()
        }

        /** What is inside a frame, given its [head] and the [rest] with the suffix. Throws if the key is another. */
        fun open(key: ByteArray, head: ByteArray, rest: ByteArray): ByteArray =
            gcm(Cipher.DECRYPT_MODE, key, rest.copyOfRange(0, 12), head, rest.copyOfRange(12, rest.size - 4))

        /** The bulb's half of the agreement, once it has proved it knows the key. */
        fun theirNonce(key: ByteArray, mine: ByteArray, answer: ByteArray): ByteArray {
            if (answer.size < 48) throw IOException("short answer")
            val from = answer.size - 48  // four bytes of return code come first
            val theirs = answer.copyOfRange(from, from + 16)
            if (!hmac(key, mine).contentEquals(answer.copyOfRange(from + 16, from + 48))) throw IOException("another key")
            return theirs
        }

        fun sessionKey(key: ByteArray, mine: ByteArray, theirs: ByteArray): ByteArray {
            val mixed = ByteArray(16) { (mine[it].toInt() xor theirs[it].toInt()).toByte() }
            return gcm(Cipher.ENCRYPT_MODE, key, mine.copyOf(12), null, mixed).copyOf(16)
        }

        fun hmac(key: ByteArray, data: ByteArray): ByteArray =
            Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(data)

        /** The head travels in the open but is signed: all of it except the prefix. */
        private fun gcm(mode: Int, key: ByteArray, iv: ByteArray, head: ByteArray?, data: ByteArray): ByteArray = try {
            Cipher.getInstance("AES/GCM/NoPadding").run {
                init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
                if (head != null) updateAAD(head, 4, HEAD - 4)
                doFinal(data)
            }
        } catch (e: java.security.GeneralSecurityException) {
            throw IOException("another key", e)
        }
    }
}
