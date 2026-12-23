package dev.sluide.editors.preview

import com.sun.net.httpserver.HttpServer
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * A local server for UI tests of pages that stay loading: its image `/held.png` answers only once [release]d (or
 * [close]d), so a page that shows it does not reach `SUCCEEDED` before; `/elsewhere` is a page that answers at once.
 * [requested] is counted down when the image is first asked for. It answers with [answer], or, without one, 404.
 */
class HeldImageServer(
    private val answer: ByteArray? = null,
) : AutoCloseable {
    val requested = CountDownLatch(1)
    private val released = CountDownLatch(1)

    // A held request must not hold the others.
    private val threads = Executors.newCachedThreadPool()
    private val http = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)

    init {
        http.createContext("/held.png") { exchange ->
            requested.countDown()
            released.await(20, TimeUnit.SECONDS)
            if (answer == null) {
                exchange.sendResponseHeaders(404, -1)
            } else {
                exchange.sendResponseHeaders(200, answer.size.toLong())
                exchange.responseBody.use { it.write(answer) }
            }
            exchange.close()
        }
        http.createContext("/elsewhere") { exchange ->
            val page = "<p>elsewhere</p>".toByteArray()
            exchange.sendResponseHeaders(200, page.size.toLong())
            exchange.responseBody.use { it.write(page) }
        }
        http.executor = threads
        http.start()
    }

    /** The server's address, without a slash at the end. */
    val address = "http://127.0.0.1:${http.address.port}"

    /** An `<img>` of the held image. */
    val image = "<img src=\"$address/held.png\">"

    /** Lets the image answer. */
    fun release() = released.countDown()

    override fun close() {
        release()
        http.stop(0)
        threads.shutdownNow()
    }
}
