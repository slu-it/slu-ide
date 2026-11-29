package dev.sluide.jsonschema.store

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpsConfigurator
import com.sun.net.httpserver.HttpsServer
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.http.HttpClient
import java.security.KeyStore
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory

/**
 * A local HTTPS server for the downloader tests (the downloader refuses plain http), with a self-signed certificate
 * for `localhost` from `test-server.p12` (made with `keytool -genkeypair -alias test -keyalg RSA -keysize 2048
 * -validity 36500 -dname CN=localhost -ext san=dns:localhost,ip:127.0.0.1 -storetype PKCS12 -storepass changeit`).
 */
internal class TestHttpsServer : AutoCloseable {
    private val handlers = ConcurrentHashMap<String, (HttpExchange) -> Unit>()
    private val executor = Executors.newCachedThreadPool()
    private val context: SSLContext = sslContext()
    private val server: HttpsServer =
        HttpsServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
            httpsConfigurator = HttpsConfigurator(context)
            executor = this@TestHttpsServer.executor
            createContext("/") { exchange ->
                requests += exchange.requestURI.rawPath + (exchange.requestURI.rawQuery?.let { "?$it" } ?: "")
                val handler = handlers[exchange.requestURI.rawPath]
                try {
                    if (handler != null) handler(exchange) else send(exchange, 404, "not found")
                } catch (_: java.io.IOException) {
                    // The client gave up (a timeout test): nothing to answer.
                } finally {
                    exchange.close()
                }
            }
            start()
        }

    /** Every request as path and query, in arrival order. */
    val requests = CopyOnWriteArrayList<String>()
    val port: Int get() = server.address.port
    val base: String get() = "https://localhost:$port"

    fun json(
        path: String,
        body: String,
        status: Int = 200,
    ) {
        handlers[path] = { send(it, status, body) }
    }

    fun on(
        path: String,
        handler: (HttpExchange) -> Unit,
    ) {
        handlers[path] = handler
    }

    fun redirect(
        path: String,
        location: String,
    ) {
        handlers[path] = {
            it.responseHeaders.add("Location", location)
            it.sendResponseHeaders(302, -1)
        }
    }

    /** A client that trusts this server's certificate and follows no redirect itself, as the real one. */
    fun client(): HttpClient =
        HttpClient
            .newBuilder()
            .sslContext(context)
            .followRedirects(HttpClient.Redirect.NEVER)
            .build()

    override fun close() {
        server.stop(0)
        executor.shutdownNow()
    }

    companion object {
        fun send(
            exchange: HttpExchange,
            status: Int,
            body: String,
        ) {
            val bytes = body.toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }

        private fun sslContext(): SSLContext {
            val store = KeyStore.getInstance("PKCS12")
            TestHttpsServer::class.java.getResourceAsStream("/dev/sluide/jsonschema/store/test-server.p12").use {
                store.load(it, "changeit".toCharArray())
            }
            val keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
            keys.init(store, "changeit".toCharArray())
            // The JDK trusts the certificate of a key entry, so the same store is the trust store.
            val trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
            trust.init(store)
            return SSLContext.getInstance("TLS").apply { init(keys.keyManagers, trust.trustManagers, null) }
        }
    }
}
