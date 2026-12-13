package com.gokhan.araclar

import android.annotation.SuppressLint
import android.bluetooth.*
import java.io.*
import java.net.*
import java.nio.ByteBuffer
import java.util.UUID

/** Telsiz paketleri: tür (1 ses, 2 konum) + veri. */
interface Link {
    fun send(type: Int, data: ByteArray)
    fun close()
}

/** Aynı Wi-Fi ağı veya telefonun erişim noktasında yayın (internet gerekmez). */
class WifiLink(private val receive: (Int, ByteArray) -> Unit, private val status: (String) -> Unit) : Link {
    private val port = 50505
    private val me = (Math.random() * Int.MAX_VALUE).toInt()
    private val socket = DatagramSocket(null).apply {
        reuseAddress = true; broadcast = true; bind(InetSocketAddress(port))
    }
    @Volatile private var targets = listOf<InetAddress>()
    private var scanned = 0L

    init {
        Thread {
            val buf = ByteArray(2048)
            val peers = HashSet<String>()
            try {
                while (!socket.isClosed) {
                    val p = DatagramPacket(buf, buf.size)
                    socket.receive(p)
                    if (p.length < 5) continue
                    val b = ByteBuffer.wrap(buf, 0, p.length)
                    if (b.int == me) continue
                    val type = b.get().toInt()
                    if (peers.add(p.address.hostAddress ?: "")) status("Bağlı cihaz sayısı: ${peers.size}")
                    receive(type, buf.copyOfRange(5, p.length))
                }
            } catch (e: IOException) {
                if (!socket.isClosed) status("Wi-Fi alımı durdu: ${e.message}")
            }
        }.start()
        status("Wi-Fi hazır: iki telefon aynı ağda olmalı")
    }

    override fun send(type: Int, data: ByteArray) {
        val now = System.currentTimeMillis()
        if (now - scanned > 5000) {
            scanned = now
            targets = NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback && (it.name.startsWith("wlan") || it.name.startsWith("ap") || it.name.startsWith("swlan") || it.name.startsWith("p2p")) }
                .flatMap { it.interfaceAddresses }.mapNotNull { it.broadcast }
        }
        val b = ByteBuffer.allocate(5 + data.size).putInt(me).put(type.toByte()).put(data).array()
        for (t in targets) try { socket.send(DatagramPacket(b, b.size, t, port)) } catch (e: IOException) { }
    }

    override fun close() = socket.close()
}

/** Eşleşmiş iki telefon arasında Bluetooth (RFCOMM). device null ise gelen bağlantı beklenir. */
@SuppressLint("MissingPermission")
class BtLink(
    adapter: BluetoothAdapter, device: BluetoothDevice?,
    private val receive: (Int, ByteArray) -> Unit, private val status: (String) -> Unit
) : Link {
    private val uuid = UUID.fromString("7b1d2c6a-4f0e-4a55-9d2b-6f3c1a9e8b34")
    private var server: BluetoothServerSocket? = null
    @Volatile private var socket: BluetoothSocket? = null
    @Volatile private var out: DataOutputStream? = null
    @Volatile private var closed = false

    init {
        Thread {
            try {
                val s = if (device == null) {
                    status("Diğer telefonun bağlanması bekleniyor…")
                    val srv = adapter.listenUsingRfcommWithServiceRecord("AraclarTelsiz", uuid)
                    server = srv
                    srv.accept().also { srv.close() }
                } else {
                    status("Bağlanılıyor…")
                    device.createRfcommSocketToServiceRecord(uuid).also { socket = it; it.connect() }
                }
                socket = s
                if (closed) { s.close(); return@Thread }
                out = DataOutputStream(BufferedOutputStream(s.outputStream))
                status("Bluetooth bağlı")
                val input = DataInputStream(BufferedInputStream(s.inputStream))
                while (!closed) {
                    val type = input.readByte().toInt()
                    val data = ByteArray(input.readUnsignedShort())
                    input.readFully(data)
                    receive(type, data)
                }
            } catch (e: IOException) {
                if (!closed) status("Bluetooth bağlantısı kesildi: ${e.message}")
            }
        }.start()
    }

    @Synchronized
    override fun send(type: Int, data: ByteArray) {
        val o = out ?: return
        try {
            o.writeByte(type); o.writeShort(data.size); o.write(data); o.flush()
        } catch (e: IOException) {
            out = null
        }
    }

    override fun close() {
        closed = true
        try { server?.close(); socket?.close() } catch (e: IOException) { }
    }
}
