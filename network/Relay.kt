package cn.jianlian.net

import computer.iroh.BiStream
import computer.iroh.Connection
import computer.iroh.Endpoint
import computer.iroh.EndpointAddr
import computer.iroh.EndpointId
import computer.iroh.EndpointOptions
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Base64
import java.util.concurrent.atomic.AtomicBoolean

private val protocol = "cn.jianlian/chat-window/1".toByteArray()
private val loopback = InetAddress.getByName("127.0.0.1")
private suspend fun exchange(conn: Connection, stream: BiStream, socket: Socket) = coroutineScope {
    val finished = CompletableDeferred<Unit>()
    val recv = stream.recv()
    val send = stream.send()
    socket.tcpNoDelay = true
    socket.soTimeout = 35000
    val down = launch(Dispatchers.IO) {
        try {
            val out = socket.getOutputStream()
            while (isActive) {
                val chunk = recv.read(64u*1024u) ?: break
                if (chunk.isEmpty()) break
                out.write(chunk)
            }
        } catch (_: Exception) { } finally { finished.complete(Unit) }
    }
    val up = launch(Dispatchers.IO) {
        try {
            val input = socket.getInputStream()
            val buffer = ByteArray(32768)
            while (isActive) {
                val n = input.read(buffer)
                if (n <= 0) break
                send.writeAll(buffer.copyOf(n))
            }
        } catch (_: Exception) { } finally { finished.complete(Unit) }
    }
    try { finished.await() } finally {
        runCatching { socket.close() }
        runCatching { conn.close(0,byteArrayOf()) }
        down.cancel()
        up.cancel()
        withContext(NonCancellable) { joinAll(up,down) }
        runCatching { recv.close();send.close();stream.close();conn.close() }
    }
}

/** The TLS client in the APK owns the socket returned here. It verifies the QR certificate pin. */
object MobileChannel {
    private val scope = CoroutineScope(SupervisorJob()+Dispatchers.IO)
    @Volatile private var endpoint: Endpoint? = null
    @JvmStatic @Synchronized fun release() {
        val old = endpoint
        endpoint = null
        if (old != null) scope.launch {runCatching { old.shutdown() };old.close()}
    }
    @JvmStatic @Synchronized fun open(id: String, relay: String?, local: String?): Socket = runBlocking(Dispatchers.IO) {
        var conn: Connection? = null
        var stream: BiStream? = null
        try {
            withTimeout(18000) {
                val ep = endpoint ?: Endpoint.bind(EndpointOptions()).also { endpoint = it }
                val peer = EndpointId.fromString(id)
                val address = EndpointAddr(peer,relay,if(local.isNullOrEmpty())emptyList() else listOf(local))
                val connection = try {ep.connect(address,protocol)} finally {address.close();peer.close()}
                conn = connection
                stream = connection.openBi()
            }
            val connected = conn!!
            val pair = stream!!
            // Immediately close the single-use loopback listener. Accept only the socket we just created.
            ServerSocket(0,1,loopback).use { listener ->
                listener.soTimeout = 2000
                val client = Socket()
                client.connect(InetSocketAddress(loopback,listener.localPort),2000)
                val proxy = listener.accept()
                if(proxy.port!=client.localPort){client.close();proxy.close();throw IOException("socket pair")}
                scope.launch {runCatching { exchange(connected,pair,proxy) }}
                client
            }
        } catch(e:Exception) {
            runCatching {conn?.close(0,byteArrayOf())}
            runCatching {conn?.close()}
            endpoint?.let {ep -> scope.launch {runCatching { ep.networkChange() }}}
            throw IOException("unreachable",e)
        }
    }
}

/** Only the plugin process starts this host. It accepts one protocol and a fixed, loopback-only TLS endpoint. */
object DesktopChannel {
    @JvmStatic fun main(args:Array<String>) {
        require(args.size==1)
        val port = args[0].toInt()
        require(port in 1024..65535)
        val input=System.`in`.bufferedReader()
        val seed=Base64.getDecoder().decode(input.readLine())
        require(seed.size==32)
        val active=AtomicBoolean(true)
        val stopping=CompletableDeferred<Unit>()
        kotlin.concurrent.thread(isDaemon=true, name="owner") {
            try {input.readLine()} catch(_:Exception){}
            active.set(false)
            stopping.complete(Unit)
        }
        runBlocking(Dispatchers.IO) {
            val ep = Endpoint.bind(EndpointOptions(secretKey=seed,alpns=listOf(protocol)))
            seed.fill(0)
            val limit = Semaphore(6)
            val incoming = launch {
                while (active.get()) {
                    val inc = ep.acceptNext() ?: break
                    if (!limit.tryAcquire()) {runCatching {inc.refuse()};inc.close();continue}
                    launch {
                        var conn:Connection? = null
                        var socket:Socket? = null
                        try {
                            val stream=withTimeout(12000){
                                val accepted=inc.accept()
                                val c=try {accepted.connect()} finally {accepted.close()}
                                conn=c
                                c.acceptBi()
                            }
                            val local=Socket()
                            socket=local
                            local.connect(InetSocketAddress(loopback,port),1800)
                            exchange(conn!!,stream,local)
                        } catch(_:Exception) {
                            runCatching {socket?.close()}
                            runCatching {conn?.close(0, byteArrayOf())}
                            runCatching {conn?.close()}
                        } finally {inc.close();limit.release()}
                    }
                }
            }
            val identity=ep.id()
            val id=identity.toString()
            identity.close()
            var prev=""
            val monitor=launch {
                while (active.get()) {
                    val info=ep.addr()
                    val relay=ep.homeRelayStatus().firstOrNull{it.isConnected}?.url ?: ""
                    val local=info.directAddresses().firstOrNull{it.matches(Regex("""(10\..*|192\.168\..*|172\.(1[6-9]|2[0-9]|3[01])\..*):[0-9]+"""))} ?: ""
                    info.close()
                    val status="LINK|$id|$relay|$local"
                    if(status!=prev){println(status);System.out.flush();prev=status}
                    delay(1500)
                }
            }
            stopping.await()
            monitor.cancel()
            incoming.cancel()
            withTimeoutOrNull(2500){ep.shutdown()}
            ep.close()
        }
    }
}
