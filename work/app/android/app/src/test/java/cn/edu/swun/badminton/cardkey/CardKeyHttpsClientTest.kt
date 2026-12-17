package cn.edu.swun.badminton.cardkey

import java.io.FileInputStream
import java.security.KeyStore
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * HTTPS 客户端配置：只信任随包/测试里固定的那张证书，并且保持主机名校验。
 * 用本地 MockWebServer 起 TLS，不访问真实服务器，也不用真实卡密。
 */
class CardKeyHttpsClientTest {

    private fun resource(name: String): String =
        javaClass.classLoader!!.getResourceAsStream(name)!!.use {
            it.readBytes().toString(Charsets.UTF_8)
        }

    private fun serverSocketFactory(p12: String): SSLSocketFactory {
        val keyStore = KeyStore.getInstance("PKCS12")
        val file = javaClass.classLoader!!.getResource(p12)!!.toURI()
        FileInputStream(java.io.File(file)).use { stream ->
            keyStore.load(stream, "testpass".toCharArray())
        }
        val keyManagers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
            .apply { init(keyStore, "testpass".toCharArray()) }
            .keyManagers
        return SSLContext.getInstance("TLS")
            .apply { init(keyManagers, null, null) }
            .socketFactory
    }

    private fun server(
        p12: String,
        respond: () -> MockResponse,
    ): MockWebServer = MockWebServer().apply {
        useHttps(serverSocketFactory(p12), false)
        start()
        enqueue(respond())
    }

    private fun pinnedClient(server: MockWebServer, certPem: String): CardKeyHttpsClient {
        val pinned = CardKeyHttpsClient.parseCertificate(certPem)
        return CardKeyHttpsClient(
            baseUrl = server.url("/").toString().trimEnd('/'),
            client = CardKeyHttpsClient.defaultClient(pinned),
        )
    }

    @Test
    fun `pinned certificate accepts the matching server and sends the expected request`() = runBlocking {
        val server = server("cardkey/localhost-server.p12") {
            MockResponse().setResponseCode(200).setBody("""{"valid":true,"serial":"0022"}""")
        }
        try {
            val client = pinnedClient(server, resource("cardkey/localhost-cert.pem"))

            assertEquals(
                CardKeyOutcome.Valid("0022"),
                client.activate("REA0022ABCDEFGH", "install-1", "Pixel 6"),
            )

            val recorded = server.takeRequest()
            assertEquals("POST", recorded.method)
            assertEquals("/api/v1/rea/activate", recorded.path)
            assertEquals(
                """{"card_key":"REA0022ABCDEFGH","install_id":"install-1","device_name":"Pixel 6"}""",
                recorded.body.readUtf8(),
            )
            assertTrue(recorded.getHeader("Content-Type")!!.startsWith("application/json"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `a server presenting an unpinned certificate is rejected`() = runBlocking {
        val server = server("cardkey/other-server.p12") {
            MockResponse().setResponseCode(200).setBody("""{"valid":true,"serial":"0022"}""")
        }
        try {
            val client = pinnedClient(server, resource("cardkey/localhost-cert.pem"))

            assertEquals(
                CardKeyOutcome.Unreachable,
                client.activate("REA0022ABCDEFGH", "install-1"),
            )
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `hostname verification stays on when the pinned certificate does not match the host`() = runBlocking {
        // 证书和固定证书一致，但证书 SAN 是 other.invalid，连接的是 localhost：
        // 主机名校验必须拒绝，不能因为证书被固定了就放过。
        val server = server("cardkey/other-server.p12") {
            MockResponse().setResponseCode(200).setBody("""{"valid":true,"serial":"0022"}""")
        }
        try {
            val client = pinnedClient(server, resource("cardkey/other-cert.pem"))

            assertEquals(
                CardKeyOutcome.Unreachable,
                client.activate("REA0022ABCDEFGH", "install-1"),
            )
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `bundled certificate is the one in the repo and has the expected pin`() {
        val cert = CardKeyHttpsClient.parseCertificate(resource("cardkey/server-cert.pem"))
        val sha256 = java.security.MessageDigest.getInstance("SHA-256")
            .digest(cert.encoded)
            .joinToString(":") { "%02X".format(it) }
        assertEquals(
            "75:29:18:58:E2:71:8F:6A:CE:84:C1:9C:AB:A8:49:D9:4D:7B:55:E3:FD:1B:45:F8:4E:56:3A:C0:71:7F:DB:2A",
            sha256,
        )
        assertEquals(listOf("47.108.21.100"), cert.subjectAlternativeNames!!
            .filter { it[0] == 7 }
            .map { it[1] as String })
    }

    @Test
    fun `trust manager rejects empty chain and client certificates`() {
        val pinned = CardKeyHttpsClient.parseCertificate(resource("cardkey/localhost-cert.pem"))
        val manager = PinnedCertificateTrustManager(pinned)
        try {
            manager.checkServerTrusted(emptyArray(), "RSA")
            throw AssertionError("empty chain should be rejected")
        } catch (expected: java.security.cert.CertificateException) {
            // ok
        }
        try {
            manager.checkClientTrusted(arrayOf(pinned), "RSA")
            throw AssertionError("client certificates should be rejected")
        } catch (expected: java.security.cert.CertificateException) {
            // ok
        }
    }

    @Test
    fun `verify posts only install id to the rea verify path`() = runBlocking {
        val server = server("cardkey/localhost-server.p12") {
            MockResponse().setResponseCode(200).setBody("""{"valid":true,"serial":"0022"}""")
        }
        try {
            val client = pinnedClient(server, resource("cardkey/localhost-cert.pem"))

            assertEquals(CardKeyOutcome.Valid("0022"), client.verify("install-1"))

            val recorded = server.takeRequest()
            assertEquals("POST", recorded.method)
            assertEquals("/api/v1/rea/verify", recorded.path)
            assertEquals("""{"install_id":"install-1"}""", recorded.body.readUtf8())
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `device name is optional and cleaned before sending`() = runBlocking {
        val server = server("cardkey/localhost-server.p12") {
            MockResponse().setResponseCode(200).setBody("""{"valid":true,"serial":"0022"}""")
            MockResponse().setResponseCode(200).setBody("""{"valid":true,"serial":"0022"}""")
            MockResponse().setResponseCode(200).setBody("""{"valid":true,"serial":"0022"}""")
            MockResponse().setResponseCode(200).setBody("""{"valid":true,"serial":"0022"}""")
        }
        try {
            val client = pinnedClient(server, resource("cardkey/localhost-cert.pem"))

            client.activate("REA0022ABCDEFGH", "install-1", null)
            assertEquals(
                """{"card_key":"REA0022ABCDEFGH","install_id":"install-1"}""",
                server.takeRequest().body.readUtf8(),
            )

            client.activate("REA0022ABCDEFGH", "install-1", "  Pixel\n6\t \r\n")
            assertEquals(
                """{"card_key":"REA0022ABCDEFGH","install_id":"install-1","device_name":"Pixel6"}""",
                server.takeRequest().body.readUtf8(),
            )

            client.activate("REA0022ABCDEFGH", "install-1", " \t\n ")
            assertEquals(
                """{"card_key":"REA0022ABCDEFGH","install_id":"install-1"}""",
                server.takeRequest().body.readUtf8(),
            )

            val longName = "A".repeat(150)
            client.activate("REA0022ABCDEFGH", "install-1", longName)
            val sent = server.takeRequest().body.readUtf8()
            assertTrue(sent.contains("\"device_name\":\"" + "A".repeat(100) + "\""))
        } finally {
            server.shutdown()
        }
    }
}
