package com.radio.xiaomiapp.discovery

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader
import java.net.URL

/**
 * UPnP 设备描述解析：提取 AVTransport / RenderingControl 控制地址
 * 版本：0.1.0
 */
object UpnpDescriptionParser {

    data class Service(val type: String, val serviceId: String, val controlUrl: String, val scpdUrl: String?)

    data class DeviceInfo(
        val friendlyName: String?,
        val manufacturer: String?,
        val modelName: String?,
        val modelDescription: String?,
        val udn: String?,
        val services: List<Service>
    ) {
        fun avTransport(): Service? = services.firstOrNull {
            it.type.contains("AVTransport", ignoreCase = true)
        }

        fun renderingControl(): Service? = services.firstOrNull {
            it.type.contains("RenderingControl", ignoreCase = true)
        }

        fun isLikelyXiaomi(): Boolean {
            val text = listOfNotNull(friendlyName, manufacturer, modelName, modelDescription)
                .joinToString(" ")
                .lowercase()
            return text.contains("xiaomi") || text.contains("小爱") || text.contains("mi speaker") ||
                text.contains("xiaomiio") || text.contains("miio") || text.contains("redmi")
        }
    }

    fun parse(xml: String, baseUrl: URL): DeviceInfo? {
        return runCatching {
            val parser = XmlPullParserFactory.newInstance().newPullParser().apply {
                setInput(StringReader(xml))
            }

            var friendlyName: String? = null
            var manufacturer: String? = null
            var modelName: String? = null
            var modelDescription: String? = null
            var udn: String? = null
            var urlBase: String? = null
            var inService = false
            var serviceType: String? = null
            var serviceId: String? = null
            var controlUrl: String? = null
            var scpdUrl: String? = null
            val services = mutableListOf<Service>()
            var depth = 0
            var deviceDepth = -1

            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        depth++
                        val name = parser.name.substringAfter(':')
                        if (name == "device") {
                            deviceDepth = depth
                        }
                        if (name == "service") {
                            inService = true
                            serviceType = null
                            serviceId = null
                            controlUrl = null
                            scpdUrl = null
                        }
                    }

                    XmlPullParser.TEXT -> {
                        val text = parser.text?.trim().orEmpty()
                        if (text.isNotEmpty()) {
                            val tag = parser.name.substringAfter(':')
                            if (!inService) {
                                when (tag) {
                                    "friendlyName" -> if (friendlyName == null && depth <= deviceDepth + 3) friendlyName = text
                                    "manufacturer" -> if (manufacturer == null) manufacturer = text
                                    "modelName" -> if (modelName == null) modelName = text
                                    "modelDescription" -> if (modelDescription == null) modelDescription = text
                                    "UDN" -> if (udn == null) udn = text
                                    "URLBase" -> if (urlBase == null) urlBase = text
                                }
                            } else {
                                when (tag) {
                                    "serviceType" -> serviceType = text
                                    "serviceId" -> serviceId = text
                                    "controlURL" -> controlUrl = text
                                    "SCPDURL" -> scpdUrl = text
                                }
                            }
                        }
                    }

                    XmlPullParser.END_TAG -> {
                        val name = parser.name.substringAfter(':')
                        if (name == "service" && inService) {
                            inService = false
                            val resolvedBase = urlBase?.let { runCatching { URL(it) }.getOrNull() } ?: baseUrl
                            if (!controlUrl.isNullOrBlank()) {
                                services += Service(
                                    type = serviceType.orEmpty(),
                                    serviceId = serviceId.orEmpty(),
                                    controlUrl = resolveUrl(resolvedBase, controlUrl),
                                    scpdUrl = scpdUrl?.let { resolveUrl(resolvedBase, it) }
                                )
                            }
                        }
                        depth--
                    }
                }
                event = parser.next()
            }

            DeviceInfo(friendlyName, manufacturer, modelName, modelDescription, udn, services)
        }.getOrNull()
    }

    fun resolveUrl(base: URL, path: String): String {
        return runCatching { URL(base, path).toString() }.getOrDefault(path)
    }
}
