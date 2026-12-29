package dev.sluide.editors.preview

import com.sun.net.httpserver.HttpServer
import java.net.InetAddress
import java.net.InetSocketAddress

/**
 * A web server on 127.0.0.1 standing in for a remote host, for tests of what a page fetches: it answers every request
 * with an empty 404 and records the paths asked for, in their order ([requested]).
 */
class RequestRecorder : AutoCloseable {
    private val lock = Object()
    private val paths = mutableListOf<String>()
    private val http = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0)

    init {
        http.createContext("/") { exchange ->
            synchronized(lock) {
                paths += exchange.requestURI.path
                lock.notifyAll()
            }
            exchange.sendResponseHeaders(404, -1)
            exchange.close()
        }
        http.start()
    }

    /** The address of [path] (starting with `/`) on this server. */
    fun url(path: String) = "http://127.0.0.1:${http.address.port}$path"

    /** The paths asked for so far, in their order. */
    val requested: List<String> get() = synchronized(lock) { paths.toList() }

    /** Waits up to [millis] for a request of [path]; returns whether it came. */
    fun await(
        path: String,
        millis: Long = 10_000,
    ): Boolean {
        val deadline = System.nanoTime() + millis * 1_000_000
        synchronized(lock) {
            while (path !in paths) {
                val left = (deadline - System.nanoTime()) / 1_000_000
                if (left <= 0) return false
                lock.wait(left)
            }
            return true
        }
    }

    override fun close() = http.stop(0)
}
