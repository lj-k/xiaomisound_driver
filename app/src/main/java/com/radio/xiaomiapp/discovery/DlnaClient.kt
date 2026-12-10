package com.radio.xiaomiapp.discovery

import com.radio.xiaomiapp.core.log.AppLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * DLNA / UPnP AVTransport 控制客户端
 * 版本：0.1.2
 */
class DlnaClient(
    private val avTransportControlUrl: String,
    private val renderingControlUrl: String? = null
) {

    companion object {
        private const val TAG = "DlnaClient"
        private const val AVT = "urn:schemas-upnp-org:service:AVTransport:1"
        private const val RCS = "urn:schemas-upnp-org:service:RenderingControl:1"

        fun buildMetadata(url: String): String = """
            <DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/">
              <item id="0" parentID="-1" restricted="1">
                <dc:title>XiaomiRadio</dc:title>
                <upnp:class>object.item.audioItem.audioBroadcast</upnp:class>
                <res protocolInfo="http-get:*:audio/mpeg:*">${escapeXml(url)}</res>
              </item>
            </DIDL-Lite>
        """.trimIndent()

        fun extractTag(xml: String, tag: String): String? {
            val pattern = Regex("<$tag[^>]*>(.*?)</$tag>", RegexOption.DOT_MATCHES_ALL)
            return pattern.find(xml)?.groupValues?.getOrNull(1)?.trim()
        }

        fun escapeXml(value: String): String = value
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")

        fun formatTime(seconds: Int): String {
            val h = seconds / 3600
            val m = (seconds % 3600) / 60
            val s = seconds % 60
            return String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
        }
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .writeTimeout(6, TimeUnit.SECONDS)
        .build()

    suspend fun setAvTransportUri(url: String, metadata: String = buildMetadata(url)): Result<Unit> =
        soap(avTransportControlUrl, AVT, "SetAVTransportURI", buildString {
            append("<InstanceID>0</InstanceID>")
            append("<CurrentURI>").append(escapeXml(url)).append("</CurrentURI>")
            append("<CurrentURIMetaData>").append(escapeXml(metadata)).append("</CurrentURIMetaData>")
        }).map { }

    suspend fun play(): Result<Unit> =
        soap(avTransportControlUrl, AVT, "Play", "<InstanceID>0</InstanceID><Speed>1</Speed>")
            .map { }

    suspend fun pause(): Result<Unit> =
        soap(avTransportControlUrl, AVT, "Pause", "<InstanceID>0</InstanceID>").map { }

    suspend fun stop(): Result<Unit> =
        soap(avTransportControlUrl, AVT, "Stop", "<InstanceID>0</InstanceID>").map { }

    suspend fun seek(positionSeconds: Int): Result<Unit> =
        soap(
            avTransportControlUrl,
            AVT,
            "Seek",
            "<InstanceID>0</InstanceID><Unit>REL_TIME</Unit><Target>${formatTime(positionSeconds)}</Target>"
        ).map { }

    suspend fun getTransportState(): Result<String> =
        soap(avTransportControlUrl, AVT, "GetTransportInfo", "<InstanceID>0</InstanceID>")
            .map { body -> extractTag(body, "CurrentTransportState") ?: "UNKNOWN" }

    suspend fun setVolume(volume: Int): Result<Unit> {
        val controlUrl = renderingControlUrl
            ?: return Result.failure(IllegalStateException("设备不支持音量控制"))
        return soap(
            controlUrl,
            RCS,
            "SetVolume",
            "<InstanceID>0</InstanceID><Channel>Master</Channel><DesiredVolume>${volume.coerceIn(0, 100)}</DesiredVolume>"
        ).map { }
    }

    suspend fun getVolume(): Result<Int> {
        val controlUrl = renderingControlUrl
            ?: return Result.failure(IllegalStateException("设备不支持音量控制"))
        return soap(
            controlUrl,
            RCS,
            "GetVolume",
            "<InstanceID>0</InstanceID><Channel>Master</Channel>"
        ).map { body -> extractTag(body, "CurrentVolume")?.toIntOrNull() ?: 0 }
    }

    private suspend fun soap(
        controlUrl: String,
        serviceType: String,
        action: String,
        arguments: String
    ): Result<String> {
        val envelope = """
            <?xml version="1.0" encoding="utf-8"?>
            <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
              <s:Body>
                <u:$action xmlns:u="$serviceType">$arguments</u:$action>
              </s:Body>
            </s:Envelope>
        """.trimIndent()

        // 必须在 IO 线程执行：调用方可能处于主线程作用域，OkHttp execute 会触发
        // NetworkOnMainThreadException 或造成 ANR。
        return withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder()
                    .url(controlUrl)
                    .header("SOAPACTION", "\"$serviceType#$action\"")
                    .header("Content-Type", "text/xml; charset=\"utf-8\"")
                    .post(envelope.toRequestBody("text/xml; charset=utf-8".toMediaType()))
                    .build()

                client.newCall(request).execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        val error = extractTag(body, "errorDescription") ?: body.take(120)
                        throw IllegalStateException("SOAP $action 失败 HTTP ${response.code}: $error")
                    }
                    body
                }
            }
        }.onFailure {
            AppLog.w(TAG, "SOAP $action 异常: ${it.message}")
        }
    }
}
