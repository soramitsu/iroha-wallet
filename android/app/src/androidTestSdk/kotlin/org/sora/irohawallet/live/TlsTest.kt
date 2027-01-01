package org.sora.irohawallet.live

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.bouncycastle.asn1.ASN1EncodableVector
import org.bouncycastle.asn1.ASN1Integer
import org.bouncycastle.asn1.DERBitString
import org.bouncycastle.asn1.DERSequence
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.AlgorithmIdentifier
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo
import org.bouncycastle.asn1.x509.Time
import org.bouncycastle.asn1.x509.V3TBSCertificateGenerator
import org.bouncycastle.asn1.x9.X9ObjectIdentifiers
import org.conscrypt.Conscrypt
import org.hyperledger.iroha.sdk.client.transport.OkHttpTransportExecutor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.WalletException
import org.sora.irohawallet.core.WalletNetwork
import java.net.InetAddress
import java.net.URI
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.spec.ECGenParameterSpec
import java.util.Date
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import kotlin.concurrent.thread

/** The secure connection of the real app. The first test reads one public answer of each network. */
@RunWith(AndroidJUnit4::class)
class TlsTest {
    private val client = walletHttpClient()

    @Test
    fun bothNetworksAnswerOverTheHybridKeyExchange() {
        for (network in WalletNetwork.entries) {
            val host = URI(network.origin).host
            (client.sslSocketFactory.createSocket(host, 443) as SSLSocket).use { socket ->
                socket.soTimeout = 30_000
                socket.startHandshake()
                assertEquals(host, "TLSv1.3", socket.session.protocol)
                assertEquals(host, "X25519MLKEM768", Conscrypt.getGroupName(socket))
            }
            val torii = Torii(OkHttpTransportExecutor(client), network.origin)
            val answer = runBlocking { Answer.of(torii.read("/v1/accounts/capabilities", timeoutMs = 60_000), "capabilities") }
            assertEquals(host, network.addressPrefix.toLong(), answer.long("network_prefix"))
        }
    }

    @Test
    fun aCertificateThatTheSystemDoesNotTrustIsRefused() {
        val server = selfSignedServer()
        val side = thread { runCatching { server.accept().use { (it as SSLSocket).startHandshake() } } }
        val torii = Torii(OkHttpTransportExecutor(client), "https://localhost:${server.localPort}")
        val refused = assertThrows(WalletException::class.java) { runBlocking { torii.read("/", timeoutMs = 60_000) } }
        assertEquals(refused.stackTraceToString(), WalletError.NotSecured, refused.error)
        server.close()
        side.join(5_000)
    }

    @Test
    fun trustAndHostNamesStayWithTheSystemAndOkHttp() {
        val usual = OkHttpClient()
        assertEquals(usual.x509TrustManager?.javaClass, client.x509TrustManager?.javaClass)
        assertSame(usual.hostnameVerifier, client.hostnameVerifier)
        // Nothing else in the process gets another TLS library.
        assertEquals(emptyList<String>(), java.security.Security.getProviders().filter(Conscrypt::isConscrypt).map { it.name })
    }

    /** A server on this device whose certificate names it rightly but comes from nobody. */
    private fun selfSignedServer(): SSLServerSocket {
        val keys = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val algorithm = AlgorithmIdentifier(X9ObjectIdentifiers.ecdsa_with_SHA256)
        val name = X500Name("CN=localhost")
        val now = System.currentTimeMillis()
        val body = V3TBSCertificateGenerator().apply {
            setSerialNumber(ASN1Integer(1))
            setSignature(algorithm)
            setIssuer(name)
            setSubject(name)
            setStartDate(Time(Date(now - DAY_MS)))
            setEndDate(Time(Date(now + DAY_MS)))
            setSubjectPublicKeyInfo(SubjectPublicKeyInfo.getInstance(keys.public.encoded))
        }.generateTBSCertificate()
        val signature = Signature.getInstance("SHA256withECDSA").run {
            initSign(keys.private)
            update(body.encoded)
            sign()
        }
        val whole = DERSequence(ASN1EncodableVector().apply { addAll(arrayOf(body, algorithm, DERBitString(signature))) })
        val certificate = CertificateFactory.getInstance("X.509").generateCertificate(whole.encoded.inputStream())
        val store = KeyStore.getInstance("PKCS12").apply {
            load(null, null)
            setKeyEntry("server", keys.private, CharArray(0), arrayOf(certificate))
        }
        val managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(store, CharArray(0)) }
        val tls = SSLContext.getInstance("TLS").apply { init(managers.keyManagers, null, null) }
        return tls.serverSocketFactory.createServerSocket(0, 1, InetAddress.getByName("localhost")) as SSLServerSocket
    }

    private companion object {
        const val DAY_MS = 86_400_000L
    }
}
