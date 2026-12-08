package com.glintwatch.core

import android.net.TrafficStats
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.UUID

/**
 * 局域网共享底层探测工具（统一互斥、全局并发上限、TrafficStats 标签与 WS-Discovery）。
 */
object LanProbeEngine {
    const val SOCKET_TAG = 0x475701

    /** 普通局域网扫描与首页定向快扫共用互斥锁，防止同时叠加发包 */
    val scanMutex = Mutex()

    /** 两个扫描入口共用 TCP 并发配额，限制同时进行的连接数。 */
    val probeSemaphore = Semaphore(24)

    /** 给当前线程 socket 打标签，消除 debug StrictMode 的 UntaggedSocketViolation 噪音 */
    fun tagSocket() {
        runCatching { TrafficStats.setThreadStatsTag(SOCKET_TAG) }
    }

    /**
     * ONVIF WS-Discovery：向 239.255.255.250:3702 发 SOAP Probe，返回 ip -> 响应体。
     */
    fun wsDiscovery(lan: Net.LocalNet, timeoutMs: Int = 2000): Map<String, String> {
        tagSocket()
        val out = LinkedHashMap<String, String>()
        var socket: DatagramSocket? = null
        try {
            val group = InetAddress.getByName("239.255.255.250")
            val network = lan.currentTransport() ?: return emptyMap()
            socket = DatagramSocket()
            network.bindSocket(socket)
            socket.soTimeout = 550
            val body = """<?xml version="1.0" encoding="UTF-8"?>
<e:Envelope xmlns:e="http://www.w3.org/2003/05/soap-envelope"
 xmlns:w="http://schemas.xmlsoap.org/ws/2004/08/addressing"
 xmlns:d="http://schemas.xmlsoap.org/ws/2005/04/discovery"
 xmlns:dn="http://www.onvif.org/ver10/network/wsdl">
 <e:Header>
  <w:MessageID>uuid:${UUID.randomUUID()}</w:MessageID>
  <w:To e:mustUnderstand="true">urn:schemas-xmlsoap-org:ws:2005:04:discovery</w:To>
  <w:Action e:mustUnderstand="true">http://schemas.xmlsoap.org/ws/2005/04/discovery/Probe</w:Action>
 </e:Header>
 <e:Body><d:Probe><d:Types>dn:NetworkVideoTransmitter</d:Types></d:Probe></e:Body>
</e:Envelope>"""
            val bytes = body.toByteArray(Charsets.UTF_8)
            socket.send(DatagramPacket(bytes, bytes.size, group, 3702))
            val deadline = System.currentTimeMillis() + timeoutMs
            val buf = ByteArray(8192)
            while (System.currentTimeMillis() < deadline) {
                val pkt = DatagramPacket(buf, buf.size)
                try {
                    socket.receive(pkt)
                } catch (_: Throwable) {
                    continue
                }
                val text = String(pkt.data, 0, pkt.length, Charsets.UTF_8)
                val addr = pkt.address?.hostAddress ?: continue
                if (!Net.isValidLanProbeTarget(addr, lan)) continue
                if (text.contains("ProbeMatch", true) || text.contains("NetworkVideoTransmitter", true)) {
                    out[addr] = text
                }
            }
        } catch (_: Throwable) {
        } finally {
            try {
                socket?.close()
            } catch (_: Throwable) {
            }
        }
        return out
    }
}
