package com.powerftp.kotlin.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.math.BigInteger
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.Principal
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.net.ssl.KeyManager
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLContext
import javax.net.ssl.X509ExtendedKeyManager

/** A self-signed certificate and private key used by the built-in Serve listener. */
class TlsIdentity(
    val privateKey: PrivateKey,
    val certificate: X509Certificate,
    val sslContext: SSLContext
)

object TlsIdentityStore {
    private const val KEY_FILE = "serve-key.der"
    private const val CERT_FILE = "serve-cert.der"

    /**
     * Loads the device's Serve identity, generating a fresh 2048-bit RSA key and
     * self-signed certificate the first time. Files live in app-private storage.
     */
    fun loadOrCreate(directory: File): TlsIdentity {
        directory.mkdirs()
        val keyFile = File(directory, KEY_FILE)
        val certFile = File(directory, CERT_FILE)
        if (keyFile.isFile && certFile.isFile) {
            try {
                val keyFactory = KeyFactory.getInstance("RSA")
                val key = keyFactory.generatePrivate(PKCS8EncodedKeySpec(keyFile.readBytes()))
                val cert = CertificateFactory.getInstance("X.509")
                    .generateCertificate(ByteArrayInputStream(certFile.readBytes())) as X509Certificate
                return buildIdentity(key, cert)
            } catch (_: Exception) {
                // A corrupt or incomplete identity is replaced below.
            }
        }
        val generator = KeyPairGenerator.getInstance("RSA")
        generator.initialize(2048, SecureRandom())
        val pair = generator.generateKeyPair()
        val certificate = SelfSignedCertificate.create(pair.private, pair.public)
        writeAtomic(keyFile, pair.private.encoded)
        writeAtomic(certFile, certificate.encoded)
        return buildIdentity(pair.private, certificate)
    }

    private fun writeAtomic(target: File, bytes: ByteArray) {
        val temp = File(target.parentFile, target.name + ".tmp")
        temp.writeBytes(bytes)
        if (target.exists() && !target.delete()) throw java.io.IOException("Could not replace ${target.name}.")
        if (!temp.renameTo(target)) throw java.io.IOException("Could not write ${target.name}.")
    }

    private fun buildIdentity(privateKey: PrivateKey, certificate: X509Certificate): TlsIdentity {
        val context = SSLContext.getInstance("TLS")
        context.init(
            arrayOf<KeyManager>(ServerKeyManager(privateKey, arrayOf(certificate))),
            null,
            SecureRandom()
        )
        return TlsIdentity(privateKey, certificate, context)
    }
}

/**
 * A minimal server key manager that hands the self-signed RSA key to JSSE without
 * needing a KeyStore implementation that is present on every Android release.
 */
private class ServerKeyManager(
    private val privateKey: PrivateKey,
    private val chain: Array<X509Certificate>
) : X509ExtendedKeyManager() {
    private val alias = "powerftp-serve"

    private fun supports(keyType: String?): Boolean =
        keyType != null && (keyType.contains("RSA", ignoreCase = true) || keyType.contains("PSS", ignoreCase = true))

    override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?): Array<String>? = null
    override fun chooseClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?): String? = null
    override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?): Array<String>? =
        if (supports(keyType)) arrayOf(alias) else null
    override fun chooseServerAlias(keyType: String?, issuers: Array<out Principal>?, socket: Socket?): String? =
        if (supports(keyType)) alias else null
    override fun chooseEngineServerAlias(keyType: String?, issuers: Array<out Principal>?, engine: SSLEngine?): String? =
        if (supports(keyType)) alias else null
    override fun getCertificateChain(alias: String?): Array<X509Certificate>? = if (alias == this.alias) chain else null
    override fun getPrivateKey(alias: String?): PrivateKey? = if (alias == this.alias) privateKey else null
}

/** Builds a small, valid X.509 v3 self-signed certificate with a hand-written DER encoder. */
object SelfSignedCertificate {
    private const val OID_SHA256_RSA = "1.2.840.113549.1.1.11"
    private const val OID_COMMON_NAME = "2.5.4.3"
    private const val OID_ORGANIZATION = "2.5.4.10"
    private const val OID_BASIC_CONSTRAINTS = "2.5.29.19"
    private const val OID_KEY_USAGE = "2.5.29.15"
    private const val OID_EXT_KEY_USAGE = "2.5.29.37"
    private const val OID_SERVER_AUTH = "1.3.6.1.5.5.7.3.1"
    private const val OID_SUBJECT_ALT_NAME = "2.5.29.17"

    fun create(privateKey: PrivateKey, publicKey: java.security.PublicKey): X509Certificate {
        val random = SecureRandom()
        val serialBytes = ByteArray(16).also { random.nextBytes(it) }
        var serial = BigInteger(1, serialBytes)
        if (serial == BigInteger.ZERO) serial = BigInteger.ONE
        val sigAlg = derSequence(derOid(OID_SHA256_RSA), derTlv(0x05, ByteArray(0)))
        val name = derSequence(
            derSet(derSequence(derOid(OID_ORGANIZATION), derTlv(0x0C, "PowerFTP".toByteArray(StandardCharsets.UTF_8)))),
            derSet(derSequence(derOid(OID_COMMON_NAME), derTlv(0x0C, "PowerFTP Mobile".toByteArray(StandardCharsets.UTF_8))))
        )
        val now = System.currentTimeMillis()
        val notBefore = Date(now - 24L * 60 * 60 * 1000)
        val calendar = Calendar.getInstance().apply {
            timeInMillis = now
            add(Calendar.YEAR, 10)
        }
        val notAfter = calendar.time
        val validity = derSequence(derUtcTime(notBefore), derUtcTime(notAfter))
        val version = derTlv(0xA0, derInteger(BigInteger.valueOf(2)))
        val extensions = derTlv(
            0xA3,
            derSequence(
                derExtension(OID_BASIC_CONSTRAINTS, true, derSequence()),
                derExtension(OID_KEY_USAGE, true, derTlv(0x03, byteArrayOf(5, 0xA0.toByte()))),
                derExtension(OID_EXT_KEY_USAGE, false, derSequence(derOid(OID_SERVER_AUTH))),
                derExtension(
                    OID_SUBJECT_ALT_NAME,
                    false,
                    derSequence(
                        derTlv(0x82, "localhost".toByteArray(StandardCharsets.US_ASCII)),
                        derTlv(0x87, byteArrayOf(127, 0, 0, 1))
                    )
                )
            )
        )
        val tbs = derSequence(
            version,
            derInteger(serial),
            sigAlg,
            name,
            validity,
            name,
            publicKey.encoded,
            extensions
        )
        val signature = Signature.getInstance("SHA256withRSA").run {
            initSign(privateKey)
            update(tbs)
            sign()
        }
        val certificateDer = derSequence(tbs, sigAlg, derTlv(0x03, concat(byteArrayOf(0), signature)))
        return CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(certificateDer)) as X509Certificate
    }

    private fun derExtension(oid: String, critical: Boolean, value: ByteArray): ByteArray {
        val parts = ArrayList<ByteArray>()
        parts.add(derOid(oid))
        if (critical) parts.add(derTlv(0x01, byteArrayOf(0xFF.toByte())))
        parts.add(derTlv(0x04, value))
        return derSequence(*parts.toTypedArray())
    }

    private fun derUtcTime(date: Date): ByteArray {
        val formatter = SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return derTlv(0x17, formatter.format(date).toByteArray(StandardCharsets.US_ASCII))
    }

    private fun derInteger(value: BigInteger): ByteArray = derTlv(0x02, value.toByteArray())

    private fun derOid(dotted: String): ByteArray {
        val parts = dotted.split('.').map { it.toLong() }
        val out = ByteArrayOutputStream()
        out.write((40 * parts[0] + parts[1]).toInt())
        for (i in 2 until parts.size) {
            var value = parts[i]
            val bytes = ArrayList<Int>()
            do {
                bytes.add((value and 0x7F).toInt())
                value = value shr 7
            } while (value > 0)
            for (j in bytes.indices.reversed()) {
                var b = bytes[j]
                if (j > 0) b = b or 0x80
                out.write(b)
            }
        }
        return derTlv(0x06, out.toByteArray())
    }

    private fun derSequence(vararg parts: ByteArray): ByteArray = derTlv(0x30, concat(*parts))
    private fun derSet(vararg parts: ByteArray): ByteArray = derTlv(0x31, concat(*parts))

    private fun derTlv(tag: Int, content: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(tag)
        val length = content.size
        if (length < 128) {
            out.write(length)
        } else {
            var remaining = length
            val lengthBytes = ArrayList<Int>()
            while (remaining > 0) {
                lengthBytes.add(remaining and 0xFF)
                remaining = remaining shr 8
            }
            out.write(0x80 or lengthBytes.size)
            for (i in lengthBytes.indices.reversed()) out.write(lengthBytes[i])
        }
        out.write(content)
        return out.toByteArray()
    }

    private fun concat(vararg parts: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        for (part in parts) out.write(part)
        return out.toByteArray()
    }
}
