package cn.edu.swun.badminton.cardkey

import java.io.ByteArrayInputStream
import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * 只信任固定证书的 TrustManager：服务端自签证书不进系统信任库，
 * 这里比对整张证书的 DER 编码；链上多于一张或编码不一致都拒绝。
 * 主机名校验保持 OkHttp 默认（按证书 SAN 校验），不在这里关闭。
 */
class PinnedCertificateTrustManager(
    private val pinned: X509Certificate,
) : X509TrustManager {
    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        throw CertificateException("client certificates are not accepted")
    }

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        if (chain == null || chain.size != 1) {
            throw CertificateException("unexpected certificate chain")
        }
        val leaf = chain[0]
        if (!pinned.encoded.contentEquals(leaf.encoded)) {
            throw CertificateException("server certificate does not match the pinned certificate")
        }
        leaf.checkValidity()
    }

    /** Android 平台会调用带 host 的重载；这里不做额外放行。 */
    fun checkServerTrusted(
        chain: Array<out X509Certificate>?,
        authType: String?,
        host: String?,
    ) {
        checkServerTrusted(chain, authType)
    }

    override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf(pinned)
}

class CardKeyHttpsClient(
    private val client: OkHttpClient,
    private val baseUrl: String = DEFAULT_BASE_URL,
) : CardKeyClient {
    override suspend fun activate(
        cardKey: String,
        installId: String,
        deviceName: String?,
    ): CardKeyOutcome {
        val cleanedDeviceName = CardKeyDeviceName.sanitize(deviceName)
        val body = buildJsonObject {
            put("card_key", cardKey)
            put("install_id", installId)
            if (cleanedDeviceName != null) put("device_name", cleanedDeviceName)
        }.toString().toRequestBody(JSON_MEDIA)
        return post(ACTIVATE_PATH, body)
    }

    override suspend fun verify(installId: String): CardKeyOutcome {
        val body = buildJsonObject {
            put("install_id", installId)
        }.toString().toRequestBody(JSON_MEDIA)
        return post(VERIFY_PATH, body)
    }

    private suspend fun post(path: String, body: okhttp3.RequestBody): CardKeyOutcome {
        val request = Request.Builder()
            .url("${baseUrl.trimEnd('/')}$path")
            .header("Accept", "application/json")
            .post(body)
            .build()

        return withContext(Dispatchers.IO) {
            try {
                client.newCall(request).execute().use { response ->
                    CardKeyResponseParser.parse(response.code, response.body?.string().orEmpty())
                }
            } catch (e: Exception) {
                // 网络错误、证书不匹配、主机名不符都被 OkHttp 抛成 IOException/SSLException。
                CardKeyOutcome.Unreachable
            }
        }
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://47.108.21.100:8443"
        const val ACTIVATE_PATH = "/api/v1/rea/activate"
        const val VERIFY_PATH = "/api/v1/rea/verify"
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

        fun parseCertificate(pem: String): X509Certificate =
            CertificateFactory.getInstance("X.509")
                .generateCertificate(ByteArrayInputStream(pem.toByteArray(Charsets.UTF_8))) as X509Certificate

        fun defaultClient(pinned: X509Certificate): OkHttpClient {
            val trustManager = PinnedCertificateTrustManager(pinned)
            val sslContext = SSLContext.getInstance("TLS").apply {
                init(null, arrayOf(trustManager), null)
            }
            return OkHttpClient.Builder()
                .sslSocketFactory(sslContext.socketFactory, trustManager)
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .callTimeout(20, TimeUnit.SECONDS)
                .build()
        }
    }
}
