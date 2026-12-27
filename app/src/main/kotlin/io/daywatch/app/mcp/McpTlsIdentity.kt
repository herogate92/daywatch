package io.daywatch.app.mcp

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.Certificate
import java.security.spec.ECGenParameterSpec
import java.util.Calendar
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocketFactory
import javax.security.auth.x500.X500Principal

/**
 * The phone's own self-signed certificate for the MCP server. No authority vouches for it, so the PC
 * recognizes the phone by [fingerprint], which travels in the connection text the user copies.
 * The private key is created in the Android Keystore and never leaves it.
 */
internal object McpTlsIdentity {
    private const val KEYSTORE = "AndroidKeyStore"
    private const val ALIAS = "daywatch_mcp_tls"
    private const val VALID_YEARS = 20

    /** SHA-256 of the certificate as lowercase hex. */
    fun fingerprint(): String = hex(MessageDigest.getInstance("SHA-256").digest(certificate().encoded))

    fun serverSocketFactory(): SSLServerSocketFactory {
        certificate()
        val keyManagers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
            .apply { init(openKeyStore(), null) }
            .keyManagers
        return SSLContext.getInstance("TLS")
            .apply { init(keyManagers, null, null) }
            .serverSocketFactory
    }

    private fun openKeyStore(): KeyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }

    @Synchronized
    private fun certificate(): Certificate {
        openKeyStore().getCertificate(ALIAS)?.let { return it }
        val start = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
        val end = Calendar.getInstance().apply { add(Calendar.YEAR, VALID_YEARS) }
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            // TLS hashes the handshake itself and asks the key to sign the finished digest
            .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256)
            .setCertificateSubject(X500Principal("CN=Daywatch"))
            .setCertificateSerialNumber(BigInteger.valueOf(System.currentTimeMillis()))
            .setCertificateNotBefore(start.time)
            .setCertificateNotAfter(end.time)
            .build()
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, KEYSTORE)
            .apply { initialize(spec) }
            .generateKeyPair()
        return openKeyStore().getCertificate(ALIAS)
    }

    private fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }
}
