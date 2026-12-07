package com.getinfinitary.android.net

import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

/**
 * The goal's "a pinned key": the phone trusts its computer by the SHA-256 SPKI pin a link names and nothing else
 * (docs/devices.md, "Keys"). The two certificates are throwaway P-256 ones made with OpenSSL for this test, and each pin
 * is what OpenSSL worked out from its certificate (`openssl x509 -pubkey | openssl pkey -pubin -outform der | sha256`,
 * written base64url without padding), so the phone's reading is checked against another tool's.
 */
@RunWith(RobolectricTestRunner::class)
class PinTrustTest {
    private fun certificate(pem: String) =
        CertificateFactory.getInstance("X.509").generateCertificate(pem.trimIndent().byteInputStream()) as X509Certificate

    private val home = certificate("""
        -----BEGIN CERTIFICATE-----
        MIIBizCCATGgAwIBAgIUMmku5Odx0slPPzvzgl4A1GQyIUgwCgYIKoZIzj0EAwIw
        GjEYMBYGA1UEAwwPSW5maW5pdGFyeSBob21lMCAXDTI2MTIwNzA5MDgzOFoYDzIx
        MjYxMTEzMDkwODM4WjAaMRgwFgYDVQQDDA9JbmZpbml0YXJ5IGhvbWUwWTATBgcq
        hkjOPQIBBggqhkjOPQMBBwNCAATstmlDt7X3S8uHMPdoRtFU23Vg41qIjtgtxDlU
        dk9lOOcJd+1KGvexu8Jed6CAu+Ba6rEoTH1s8X+/NjH3X+Eko1MwUTAdBgNVHQ4E
        FgQUWmUvlG5sGoEnCuf4vBUd1oUV5ZUwHwYDVR0jBBgwFoAUWmUvlG5sGoEnCuf4
        vBUd1oUV5ZUwDwYDVR0TAQH/BAUwAwEB/zAKBggqhkjOPQQDAgNIADBFAiEApZKW
        +LM4s/hcNsMTazuKiQLCPY93stoc7h1gBkE7/DQCIAqcPPCnh8NDxCQRkWLwVYJI
        k2NnVk/ldoEvyZJymHvd
        -----END CERTIFICATE-----
    """)
    private val homePin = "9-SXtQeZ6y3E7sHSZKgCuIsIkz8ItdIBluzCvlPwDok"

    private val other = certificate("""
        -----BEGIN CERTIFICATE-----
        MIIBizCCATGgAwIBAgIUK9bifsMA9FDftlQzWjF6VmHqQFkwCgYIKoZIzj0EAwIw
        GjEYMBYGA1UEAwwPSW5maW5pdGFyeSBob21lMCAXDTI2MTIwNzA5MDgzOFoYDzIx
        MjYxMTEzMDkwODM4WjAaMRgwFgYDVQQDDA9JbmZpbml0YXJ5IGhvbWUwWTATBgcq
        hkjOPQIBBggqhkjOPQMBBwNCAASX4xHquiAdka2r3p6tixKaiHGeTTQFjsb+4gxw
        9ybShNW8ED1Hefw7GRC4ARlOkB5URmMnVxAMmLg29kBMYo+Ko1MwUTAdBgNVHQ4E
        FgQUTuWxHP+LRW0e3QhtGRpNzccf2GswHwYDVR0jBBgwFoAUTuWxHP+LRW0e3Qht
        GRpNzccf2GswDwYDVR0TAQH/BAUwAwEB/zAKBggqhkjOPQQDAgNIADBFAiBXxDvV
        UVfZAKyDpO95TDGCX5gObsqXLdWKLOurVIJy9gIhAMkhCCcSeASWJ+2EHz8ePd8X
        7rqppa0PsexdaVVTx8+D
        -----END CERTIFICATE-----
    """)

    @Test
    fun readsTheComputersPinAsOpenSslWorksItOut() {
        assertTrue(PhoneIdentity.pin(home) == homePin)
    }

    @Test
    fun trustsTheComputerTheLinkNames() {
        val trust = PinTrust(homePin)
        trust.checkServerTrusted(arrayOf(home), "ECDHE_ECDSA")
        assertFalse(trust.rejected.get())
    }

    @Test
    fun refusesAnotherKeyAndSaysItWasAnotherComputer() {
        val trust = PinTrust(homePin)
        assertThrows(CertificateException::class.java) { trust.checkServerTrusted(arrayOf(other), "ECDHE_ECDSA") }
        assertTrue(trust.rejected.get())
    }

    @Test
    fun refusesAnEmptyChainAndEveryClient() {
        val trust = PinTrust(homePin)
        assertThrows(CertificateException::class.java) { trust.checkServerTrusted(emptyArray(), "ECDHE_ECDSA") }
        assertThrows(CertificateException::class.java) { trust.checkClientTrusted(arrayOf(home), "ECDHE_ECDSA") }
    }
}
