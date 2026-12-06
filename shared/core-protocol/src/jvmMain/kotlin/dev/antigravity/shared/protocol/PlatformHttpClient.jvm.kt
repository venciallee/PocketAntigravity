package dev.antigravity.shared.protocol

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import okhttp3.ConnectionPool
import okhttp3.CookieJar
import okhttp3.Dispatcher
import okio.ByteString.Companion.toByteString
import java.net.Proxy
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

public actual fun currentTimeMillis(): Long = System.currentTimeMillis()

public actual fun platformTransportEngineName(): String = "KMP-OkHttp"

internal actual fun logProtocolDiagnostic(message: String) {
    println("[CloudRelay] $message")
}

internal actual fun createManagedPlatformHttpClient(
    endpointHost: String,
    config: TlsEngineConfig,
): ManagedPlatformHttpClient {
    val pinnedHex = config.normalizedPinnedHex
    val isLocalHost = LocalHostClassifier.isPrivateOrTailscaleHost(endpointHost)
    val pool = ConnectionPool(5, 5, TimeUnit.MINUTES)

    val client = HttpClient(OkHttp) {
        expectSuccess = false
        engine {
            config {
                connectionPool(pool)
                dispatcher(
                    Dispatcher().apply {
                        maxRequests = 64
                        maxRequestsPerHost = 16
                    }
                )
                cookieJar(CookieJar.NO_COOKIES)
                connectTimeout(config.connectTimeoutMs, TimeUnit.MILLISECONDS)
                // Keep HTTP/2 sockets alive across aggressive 5G/5GA CG-NAT timers and detect silent dead flows.
                pingInterval(30_000L, TimeUnit.MILLISECONDS)
                if (config.isStreaming) {
                    // Long-lived server push streams must not self-abort on idle read or fixed call duration.
                    readTimeout(0L, TimeUnit.MILLISECONDS)
                    writeTimeout(maxOf(95_000L, config.requestTimeoutMs), TimeUnit.MILLISECONDS)
                    callTimeout(0L, TimeUnit.MILLISECONDS)
                } else {
                    // Allow up to 65s cold Direct Cloud GetConversation hydrations, 45s StartCascade, & 60s photo uploads;
                    // individual RPCs enforce exact tighter deadlines via withSafeTimeoutOrNull.
                    readTimeout(maxOf(95_000L, config.requestTimeoutMs), TimeUnit.MILLISECONDS)
                    writeTimeout(maxOf(95_000L, config.requestTimeoutMs), TimeUnit.MILLISECONDS)
                    callTimeout(maxOf(180_000L, config.requestTimeoutMs * 3), TimeUnit.MILLISECONDS)
                }
                if (config.bypassProxyForLocalHosts && isLocalHost) {
                    proxy(Proxy.NO_PROXY)
                }

                if (pinnedHex != null || (config.allowLocalSelfSignedTofu && isLocalHost)) {
                    val defaultTm = defaultSystemTrustManager()
                    val customTm = AntigravityX509TrustManager(
                        delegate = defaultTm,
                        pinnedHex = pinnedHex,
                        allowLocalTofu = config.allowLocalSelfSignedTofu && isLocalHost,
                    )
                    val sslContext = SSLContext.getInstance("TLS").apply {
                        init(null, arrayOf(customTm), SecureRandom())
                    }
                    sslSocketFactory(sslContext.socketFactory, customTm)
                    hostnameVerifier(
                        HostnameVerifier { hostname, session ->
                            if (pinnedHex != null ||
                                (config.allowLocalSelfSignedTofu && LocalHostClassifier.isPrivateOrTailscaleHost(hostname))
                            ) {
                                true
                            } else {
                                okhttp3.internal.tls.OkHostnameVerifier.verify(hostname, session)
                            }
                        }
                    )
                }
            }
        }
    }
    return ManagedPlatformHttpClient(
        client = client,
        onEvictIdleConnections = { pool.evictAll() },
    )
}

private fun defaultSystemTrustManager(): X509TrustManager {
    val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
    tmf.init(null as KeyStore?)
    return tmf.trustManagers.filterIsInstance<X509TrustManager>().first()
}

private class AntigravityX509TrustManager(
    private val delegate: X509TrustManager,
    private val pinnedHex: String?,
    private val allowLocalTofu: Boolean,
) : X509TrustManager {
    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        delegate.checkClientTrusted(chain, authType)
    }

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        val leaf = chain?.firstOrNull()
        if (pinnedHex != null) {
            if (leaf == null) throw CertificateException("Missing server certificate for SHA-256 pin verification")
            val actualHex = leaf.encoded.toByteString().sha256().hex()
            if (!LocalHostClassifier.matchesSha256Pin(actualHex, pinnedHex)) {
                throw CertificateException("TLS SHA-256 pin mismatch: actual=$actualHex expected=$pinnedHex")
            }
            return
        }
        if (allowLocalTofu) {
            return
        }
        delegate.checkServerTrusted(chain, authType)
    }

    override fun getAcceptedIssuers(): Array<X509Certificate> = delegate.acceptedIssuers
}
