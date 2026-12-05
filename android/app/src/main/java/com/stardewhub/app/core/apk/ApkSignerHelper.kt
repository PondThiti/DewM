package com.stardewhub.app.core.apk

import android.content.Context
import com.android.apksig.ApkSigner
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo
import org.bouncycastle.cert.X509v3CertificateBuilder
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Date
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Generates and persists a local RSA-2048 X.509 signing certificate in PKCS12 format
 * so future SMAPI updates are signed with the same key and upgrade cleanly without
 * package signature mismatch. Signs APKs with Google's apksig (v1 + v2 + v3).
 */
@Singleton
class ApkSignerHelper @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val keystoreFile: File
        get() = File(context.filesDir, KEYSTORE_FILENAME)

    suspend fun signApk(inputApk: File, outputApk: File): File = withContext(Dispatchers.IO) {
        require(inputApk.exists()) { "Input APK not found: ${inputApk.absolutePath}" }
        outputApk.parentFile?.mkdirs()
        if (outputApk.exists()) outputApk.delete()

        val (privateKey, certificate) = loadOrCreateSigningIdentity()
        val signerConfig = ApkSigner.SignerConfig.Builder(
            KEY_ALIAS,
            privateKey,
            listOf(certificate)
        ).build()

        val signer = ApkSigner.Builder(listOf(signerConfig))
            .setInputApk(inputApk)
            .setOutputApk(outputApk)
            .setMinSdkVersion(26)
            .setV1SigningEnabled(true)
            .setV2SigningEnabled(true)
            .setV3SigningEnabled(true)
            .build()

        signer.sign()
        outputApk
    }

    private fun loadOrCreateSigningIdentity(): Pair<PrivateKey, X509Certificate> {
        val passwordChars = KEYSTORE_PASSWORD.toCharArray()
        if (keystoreFile.exists()) {
            val loaded = runCatching {
                val ks = KeyStore.getInstance("PKCS12")
                FileInputStream(keystoreFile).use { ks.load(it, passwordChars) }
                val key = ks.getKey(KEY_ALIAS, passwordChars) as PrivateKey
                val cert = ks.getCertificate(KEY_ALIAS) as X509Certificate
                key to cert
            }.getOrNull()
            if (loaded != null) return loaded
        }

        // Generate fresh RSA-2048 key pair and 30-year self-signed X.509 certificate
        val bcProvider = BouncyCastleProvider()
        val keyPairGenerator = KeyPairGenerator.getInstance("RSA")
        keyPairGenerator.initialize(2048, SecureRandom())
        val keyPair = keyPairGenerator.generateKeyPair()

        val now = System.currentTimeMillis()
        val notBefore = Date(now - 24L * 60L * 60L * 1000L)
        val notAfter = Date(now + 30L * 365L * 24L * 60L * 60L * 1000L)
        val subject = X500Name("CN=DewM Local Patcher, O=NomeDesu, C=TH")
        val serial = BigInteger(64, SecureRandom()).abs()

        val pubKeyInfo = SubjectPublicKeyInfo.getInstance(keyPair.public.encoded)
        val certBuilder = X509v3CertificateBuilder(
            subject,
            serial,
            notBefore,
            notAfter,
            subject,
            pubKeyInfo
        )
        val contentSigner = JcaContentSignerBuilder("SHA256withRSA")
            .setProvider(bcProvider)
            .build(keyPair.private)
        val certHolder = certBuilder.build(contentSigner)
        val certificate = JcaX509CertificateConverter()
            .setProvider(bcProvider)
            .getCertificate(certHolder)

        val ks = KeyStore.getInstance("PKCS12")
        ks.load(null, null)
        ks.setKeyEntry(KEY_ALIAS, keyPair.private, passwordChars, arrayOf(certificate))
        FileOutputStream(keystoreFile).use { ks.store(it, passwordChars) }

        return keyPair.private to certificate
    }

    companion object {
        private const val KEYSTORE_FILENAME = "smapi_signing_keystore.p12"
        private const val KEY_ALIAS = "stardewhub_smapi"
        private const val KEYSTORE_PASSWORD = "stardewhub-local-signer"
    }
}
