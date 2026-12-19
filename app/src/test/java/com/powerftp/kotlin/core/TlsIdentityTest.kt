package com.powerftp.kotlin.core

import java.io.File
import java.nio.file.Files
import java.security.Signature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TlsIdentityTest {
    @Test
    fun createsAValidSelfSignedCertificateAndReloadsIt() {
        val dir = Files.createTempDirectory("powerftp-tls-test").toFile()
        try {
            val first = TlsIdentityStore.loadOrCreate(dir)
            val cert = first.certificate
            cert.checkValidity()
            assertTrue(cert.subjectX500Principal.name.contains("CN=PowerFTP Mobile"))
            assertEquals(cert, cert)
            assertTrue(cert.subjectAlternativeNames.any { it.toString().contains("localhost") })
            assertTrue(cert.subjectAlternativeNames.any { it.toString().contains("127.0.0.1") })
            val verifier = Signature.getInstance(cert.sigAlgName)
            verifier.initVerify(cert.publicKey)
            verifier.update(cert.tbsCertificate)
            assertTrue(verifier.verify(cert.signature))

            val second = TlsIdentityStore.loadOrCreate(dir)
            assertTrue(first.certificate.encoded.contentEquals(second.certificate.encoded))
            val files = dir.listFiles()?.map { it.name } ?: emptyList()
            assertTrue(files.contains("serve-key.der"))
            assertTrue(files.contains("serve-cert.der"))
        } finally {
            dir.deleteRecursively()
        }
    }
}
