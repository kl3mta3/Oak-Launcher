package app.oak.launcher.companion

import android.util.Base64
import org.json.JSONObject
import java.io.DataInputStream
import java.io.IOException
import java.io.OutputStream
import java.math.BigInteger
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.RSAPublicKey

private class DebugLink(private val address: String) : AutoCloseable {
    private class Packet(val command: Int, val arg0: Int, val arg1: Int, val data: ByteArray)

    private val socket = Socket()
    private lateinit var input: DataInputStream
    private lateinit var output: OutputStream
    private var nextId = 1

    fun connect(onAsk: () -> Unit) {
        socket.connect(InetSocketAddress(address, 5555), 5000)
        socket.tcpNoDelay = true
        socket.soTimeout = 10_000
        input = DataInputStream(socket.getInputStream())
        output = socket.getOutputStream()
        send(CNXN, 0x01000000, 4096, "host::\u0000".toByteArray())
        val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        var step = 0
        while (true) {
            val packet = read()
            if (packet.command == CNXN) return
            if (packet.command != AUTH || packet.arg0 != 1) throw IOException("Unexpected answer")
            when (step++) {
                0 -> send(AUTH, 2, 0, sign(keys, packet.data))
                1 -> {
                    onAsk()
                    socket.soTimeout = 90_000
                    send(AUTH, 3, 0, publicKey(keys.public as RSAPublicKey))
                }
                else -> throw IOException("Not allowed")
            }
        }
    }

    fun shell(command: String): String {
        socket.soTimeout = 20_000
        val local = nextId++
        send(OPEN, local, 0, "shell:$command\u0000".toByteArray())
        val text = StringBuilder()
        while (true) {
            val packet = read()
            if (packet.arg1 != local) continue
            when (packet.command) {
                WRTE -> {
                    text.append(String(packet.data, Charsets.UTF_8))
                    send(OKAY, local, packet.arg0, ByteArray(0))
                }
                CLSE -> {
                    send(CLSE, local, packet.arg0, ByteArray(0))
                    return text.toString()
                }
            }
        }
    }

    override fun close() {
        try {
            socket.close()
        } catch (e: Exception) {
        }
    }

    private fun send(command: Int, arg0: Int, arg1: Int, data: ByteArray) {
        val buffer = ByteBuffer.allocate(24 + data.size).order(ByteOrder.LITTLE_ENDIAN)
        buffer.putInt(command).putInt(arg0).putInt(arg1).putInt(data.size)
        buffer.putInt(data.sumOf { it.toInt() and 0xff }).putInt(command.inv()).put(data)
        output.write(buffer.array())
        output.flush()
    }

    private fun read(): Packet {
        val head = ByteArray(24)
        input.readFully(head)
        val buffer = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN)
        val command = buffer.getInt()
        val arg0 = buffer.getInt()
        val arg1 = buffer.getInt()
        val size = buffer.getInt()
        buffer.getInt()
        if (buffer.getInt() != command.inv() || size !in 0..1_048_576) throw IOException("Unexpected answer")
        return Packet(command, arg0, arg1, ByteArray(size).also { input.readFully(it) })
    }

    private fun sign(keys: KeyPair, token: ByteArray): ByteArray =
        Signature.getInstance("NONEwithRSA").run {
            initSign(keys.private)
            update(SHA1_PREFIX + token)
            sign()
        }

    private fun publicKey(key: RSAPublicKey): ByteArray {
        val word = BigInteger.ONE.shiftLeft(32)
        val modulus = key.modulus
        val buffer = ByteBuffer.allocate(524).order(ByteOrder.LITTLE_ENDIAN)
        buffer.putInt(64)
        buffer.putInt(word.subtract(modulus.modInverse(word)).toInt())
        buffer.put(littleEndian(modulus))
        buffer.put(littleEndian(BigInteger.ONE.shiftLeft(4096).mod(modulus)))
        buffer.putInt(key.publicExponent.toInt())
        return (Base64.encodeToString(buffer.array(), Base64.NO_WRAP) + " oak@phone\u0000").toByteArray()
    }

    private fun littleEndian(value: BigInteger): ByteArray {
        val bytes = value.toByteArray().reversedArray()
        return bytes.copyOf(256)
    }

    private companion object {
        const val CNXN = 0x4e584e43
        const val AUTH = 0x48545541
        const val OPEN = 0x4e45504f
        const val OKAY = 0x59414b4f
        const val CLSE = 0x45534c43
        const val WRTE = 0x45545257
        val SHA1_PREFIX = byteArrayOf(
            0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14,
        )
    }
}

class TvState(val homeReady: Boolean, val homeOn: Boolean, val airplay: Boolean, val airplayOpens: Boolean)

object TvSetup {
    private const val OAK = "com.oaklauncher"
    private const val AIRPLAY = "io.github.jqssun.airplay"

    fun state(host: String, code: String): TvState? {
        val json: JSONObject = OakClient.config(host, code) ?: return null
        return TvState(
            json.optBoolean("homeReady"),
            json.optBoolean("homeService"),
            json.optBoolean("airplay"),
            json.optBoolean("airplayOpens"),
        )
    }

    fun run(host: String, code: String, airplay: Boolean?, onStep: (String) -> Unit): SendResult {
        OakClient.tell(host, code, "/setup/wait")
        return try {
            apply(host, code, airplay, onStep)
        } finally {
            OakClient.tell(host, code, "/setup/done")
        }
    }

    private fun apply(host: String, code: String, airplay: Boolean?, onStep: (String) -> Unit): SendResult {
        onStep("Connecting to the TV")
        var asked = false
        try {
            DebugLink(OakClient.address(host)).use { link ->
                link.connect {
                    asked = true
                    onStep("Look at the TV and allow the debugging request")
                }
                onStep("Setting up")
                link.shell("pm grant $OAK android.permission.WRITE_SECURE_SETTINGS")
                if (airplay != null) {
                    link.shell("appops set $AIRPLAY SYSTEM_ALERT_WINDOW ${if (airplay) "allow" else "default"}")
                    val now = link.shell("appops get $AIRPLAY SYSTEM_ALERT_WINDOW").contains("SYSTEM_ALERT_WINDOW: allow")
                    if (now != airplay) return SendResult(false, "The TV did not accept the AirPlay setting")
                }
            }
        } catch (e: SocketTimeoutException) {
            return SendResult(false, if (asked) "Nobody allowed the request on the TV. Try again." else NO_ANSWER)
        } catch (e: IOException) {
            return SendResult(false, if (asked) "The request was not allowed on the TV" else NO_ANSWER)
        } catch (e: Exception) {
            return SendResult(false, "Setup stopped before it finished. Try again.")
        }
        val home = OakClient.enableHome(host, code)
        return when (airplay) {
            true -> SendResult(true, "AirPlay will open when a phone connects")
            false -> SendResult(true, "AirPlay will no longer open by itself")
            null -> home
        }
    }

    private const val NO_ANSWER =
        "The TV did not answer. Turn on ADB debugging in the TV's Developer options, then try again."
}
