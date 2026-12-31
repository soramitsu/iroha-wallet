package org.sora.irohawallet.live

import okhttp3.OkHttpClient
import org.conscrypt.Conscrypt
import java.security.KeyStore
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * The client for all of the wallet's own requests and relay sockets.
 *
 * TAIRA accepts only TLS 1.3 with the X25519MLKEM768 key exchange. The TLS library of Android 15
 * and older does not offer it, so the wallet brings Conscrypt and uses it here alone. Which
 * servers to trust stays the system's decision, and OkHttp still checks the host name.
 */
internal fun walletHttpClient(): OkHttpClient {
    val trust = systemTrust()
    val tls = SSLContext.getInstance("TLS", Conscrypt.newProvider()).apply { init(null, arrayOf(trust), null) }
    return OkHttpClient.Builder().sslSocketFactory(tls.socketFactory, trust).build()
}

/** The certificate authorities of this device, as every other app sees them. */
internal fun systemTrust(): X509TrustManager =
    TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        .apply { init(null as KeyStore?) }
        .trustManagers.filterIsInstance<X509TrustManager>().single()
