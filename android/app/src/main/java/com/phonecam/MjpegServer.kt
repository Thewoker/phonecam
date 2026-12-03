package com.phonecam

import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/** Servidor MJPEG por HTTP (puerto 8080) + anuncio por UDP broadcast para que el escritorio lo encuentre solo. */
class MjpegServer(private val port: Int = 8080) {
    private val lock = Object()
    @Volatile private var frame: ByteArray? = null
    @Volatile private var seq = 0L
    @Volatile private var running = false
    @Volatile var clients = 0; private set
    private var server: ServerSocket? = null

    fun publish(jpeg: ByteArray) = synchronized(lock) { frame = jpeg; seq++; lock.notifyAll() }

    fun start() {
        running = true
        server = ServerSocket(port)
        thread(isDaemon = true, name = "mjpeg-accept") {
            while (running) {
                val s = try { server!!.accept() } catch (e: Exception) { break }
                thread(isDaemon = true) { serve(s) }
            }
        }
        thread(isDaemon = true, name = "announce") {
            DatagramSocket().use { ds ->
                ds.broadcast = true
                val msg = "PHONECAM $port ${android.os.Build.MODEL}".toByteArray()
                while (running) {
                    try { ds.send(DatagramPacket(msg, msg.size, InetAddress.getByName("255.255.255.255"), 45454)) } catch (_: Exception) {}
                    Thread.sleep(1000)
                }
            }
        }
    }

    private fun serve(s: Socket) = s.use {
        it.tcpNoDelay = true
        val reader = BufferedReader(InputStreamReader(it.getInputStream()))
        while (reader.readLine()?.isNotEmpty() == true) { /* ignorar cabeceras */ }
        val out = it.getOutputStream().buffered(256 * 1024)
        out.write(("HTTP/1.0 200 OK\r\nCache-Control: no-cache\r\nConnection: close\r\n" +
                "Content-Type: multipart/x-mixed-replace; boundary=frame\r\n\r\n").toByteArray())
        clients++
        var last = -1L
        try {
            while (running) {
                val f: ByteArray = synchronized(lock) {
                    while (seq == last && running) lock.wait(1000)
                    last = seq
                    frame
                } ?: continue
                out.write("--frame\r\nContent-Type: image/jpeg\r\nContent-Length: ${f.size}\r\n\r\n".toByteArray())
                out.write(f); out.write("\r\n".toByteArray()); out.flush()
            }
        } catch (_: Exception) {
        } finally { clients-- }
    }

    fun stop() { running = false; try { server?.close() } catch (_: Exception) {}; synchronized(lock) { lock.notifyAll() } }
}
