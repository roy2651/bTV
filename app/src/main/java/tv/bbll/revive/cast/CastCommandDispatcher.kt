package tv.bbll.revive.cast

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import tv.bbll.revive.network.GsonExt.optStr
import java.net.URLDecoder

/**
 * Pure-JVM testable command dispatcher for BiliLink NVA JSON commands and DLNA/UPnP SOAP actions.
 * Decouples protocol parsing and response construction from Android lifecycle, [android.media.AudioManager],
 * and socket servers in [CastManager].
 */
internal class CastCommandDispatcher(
    private val bridgeProvider: () -> CastPlayerBridge?,
    private val dispatchOnMain: (() -> Unit) -> Unit,
    private val getVolumePercent: () -> Int,
    private val setVolumePercent: (Int) -> Unit
) {
    @Volatile
    var lastCastUri: String = ""
        private set

    @Volatile
    var lastCastMeta: String = ""
        private set

    fun handleNvaCommand(action: String, jsonPayload: String, clientIp: String): String {
        val json = CastPayloadParser.parseJsonObject(jsonPayload)
        val normalized = action.trim()
        val bridge = bridgeProvider()

        return when {
            normalized.equals("Play", ignoreCase = true) ||
                normalized.equals("PlayMedia", ignoreCase = true) ||
                normalized.equals("Projection", ignoreCase = true) -> {
                val req = CastPayloadParser.parsePlayRequest(json, jsonPayload)
                CastDebugLog.log(
                    "CMD",
                    "解析 Play: aid=${req.aid} bvid=${req.bvid} cid=${req.cid} epId=${req.epId} roomId=${req.roomId} start=${req.startPosSec}s type=${req.contentType}"
                )
                if (req.aid > 0L || req.bvid.isNotEmpty() || req.epId > 0L || req.roomId > 0L) {
                    dispatchOnMain { bridge?.onCastPlay(req) }
                    okJson()
                } else {
                    CastDebugLog.log("ERR", "Play 指令未解析到有效视频ID，原始载荷: $jsonPayload")
                    okJson(code = 0, msg = "no_id_parsed")
                }
            }

            normalized.equals("Pause", ignoreCase = true) -> {
                dispatchOnMain { bridge?.onCastPause() }
                okJson()
            }

            normalized.equals("Resume", ignoreCase = true) -> {
                dispatchOnMain { bridge?.onCastResume() }
                okJson()
            }

            normalized.equals("Stop", ignoreCase = true) -> {
                dispatchOnMain { bridge?.onCastStop() }
                okJson()
            }

            normalized.equals("Seek", ignoreCase = true) -> {
                val sec = CastPayloadParser.extractLong(json, "seekTs", "position", "pos", "target", "time", "progress")
                val ms = if (sec > 86400L * 10) sec else sec * 1000L
                CastDebugLog.log("CMD", "Seek -> ${ms}ms (raw=$sec)")
                dispatchOnMain { bridge?.onCastSeek(ms) }
                okJson()
            }

            normalized.equals("SetVolume", ignoreCase = true) -> {
                val vol = CastPayloadParser.extractInt(json, "volume", "vol", "value", defaultVal = -1)
                if (vol in 0..100) {
                    setVolumePercent(vol)
                }
                okJson()
            }

            normalized.equals("GetVolume", ignoreCase = true) -> {
                val vol = getVolumePercent()
                JsonObject().apply {
                    addProperty("volume", vol)
                    addProperty("currentVolume", vol)
                    addProperty("code", 0)
                }.toString()
            }

            normalized.equals("SetPlaySpeed", ignoreCase = true) ||
                normalized.equals("PlaySpeed", ignoreCase = true) -> {
                val speed = CastPayloadParser.extractDouble(json, "speed", "playSpeed", "rate", defaultVal = 1.0).toFloat()
                if (speed in 0.25f..4.0f) {
                    dispatchOnMain { bridge?.onCastSetSpeed(speed) }
                }
                okJson()
            }

            normalized.equals("SetDanmaku", ignoreCase = true) ||
                normalized.equals("DanmakuSwitch", ignoreCase = true) -> {
                val enabled = CastPayloadParser.extractBool(json, "switch", "open", "enable", "danmakuSwitch", "danmaku") ?: true
                dispatchOnMain { bridge?.onCastSetDanmaku(enabled) }
                okJson()
            }

            normalized.equals("SetQuality", ignoreCase = true) ||
                normalized.equals("SwitchQuality", ignoreCase = true) -> {
                val qn = CastPayloadParser.extractInt(json, "qn", "quality", defaultVal = 0)
                if (qn > 0) {
                    dispatchOnMain { bridge?.onCastSetQuality(qn) }
                }
                okJson()
            }

            normalized.equals("GetPlayStatus", ignoreCase = true) ||
                normalized.equals("GetPositionInfo", ignoreCase = true) ||
                normalized.equals("GetTransportInfo", ignoreCase = true) ||
                normalized.equals("GetMediaInfo", ignoreCase = true) -> {
                val state = bridge?.getCastPlaybackState() ?: CastPlaybackState()
                JsonObject().apply {
                    addProperty("code", 0)
                    addProperty("playStatus", state.status)
                    addProperty("status", state.status)
                    addProperty("state", state.dlnaTransportState)
                    addProperty("position", state.positionMs / 1000L)
                    addProperty("currentPosition", state.positionMs / 1000L)
                    addProperty("duration", state.durationMs / 1000L)
                    addProperty("speed", state.speed.toDouble())
                    addProperty("volume", getVolumePercent())
                    addProperty("danmakuSwitch", state.danmakuEnabled)
                    addProperty("aid", state.aid)
                    addProperty("bvid", state.bvid)
                    addProperty("cid", state.cid)
                    addProperty("epId", state.epId)
                    addProperty("title", state.title)
                }.toString()
            }

            else -> {
                CastDebugLog.log("CMD", "未识别 NVA 指令: action=$action payload=$jsonPayload (from $clientIp)")
                okJson()
            }
        }
    }

    fun handleSoapAction(path: String, soapAction: String, body: String, clientIp: String): String {
        val actionName = soapAction.substringAfter('#', "").ifEmpty {
            Regex("<u:([A-Za-z0-9_]+)").find(body)?.groupValues?.getOrNull(1) ?: "Action"
        }
        val serviceType = soapAction.substringBefore('#', "").ifEmpty {
            when {
                path.contains("NirvanaControl", ignoreCase = true) -> CastXmlTemplates.SERVICE_NIRVANA
                path.contains("RenderingControl", ignoreCase = true) -> CastXmlTemplates.SERVICE_RENDERING
                path.contains("ConnectionManager", ignoreCase = true) -> CastXmlTemplates.SERVICE_CONNECTION
                else -> CastXmlTemplates.SERVICE_AV_TRANSPORT
            }
        }

        CastDebugLog.lastCommand = "SOAP:$actionName"

        // If the phone sends JSON inside a NirvanaControl SOAP <Message> tag, dispatch it to the same handler
        val msgMatch = Regex("<Message[^>]*>(.*?)</Message>", RegexOption.DOT_MATCHES_ALL).find(body)
        if (msgMatch != null) {
            val rawMsg = CastPayloadParser.unescapeXml(msgMatch.groupValues[1]).trim()
            val json = runCatching { JsonParser.parseString(rawMsg).asJsonObject }.getOrNull()
            val cmd = json?.optStr("action").orEmpty()
                .ifEmpty { json?.optStr("command").orEmpty() }
                .ifEmpty { actionName }
            val resp = handleNvaCommand(cmd, rawMsg, clientIp)
            return CastXmlTemplates.buildSoapResponse(
                serviceType,
                actionName,
                "<Result>${CastXmlTemplates.escapeXml(resp)}</Result>"
            )
        }

        val bridge = bridgeProvider()
        val state = runCatching { bridge?.getCastPlaybackState() }.getOrNull() ?: CastPlaybackState()
        val bodyXml = when {
            actionName.equals("SetAVTransportURI", ignoreCase = true) -> {
                handleSetAVTransportUri(body, bridge)
                ""
            }

            actionName.equals("Seek", ignoreCase = true) -> {
                val target = Regex("<Target[^>]*>(.*?)</Target>", RegexOption.DOT_MATCHES_ALL)
                    .find(body)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                val seekMs = CastPayloadParser.parseHmsToMs(target)
                CastDebugLog.log("CMD", "SOAP Seek target=$target -> ${seekMs}ms")
                if (seekMs >= 0L) {
                    dispatchOnMain { bridge?.onCastSeek(seekMs) }
                }
                ""
            }

            actionName.equals("GetMediaInfo", ignoreCase = true) -> {
                val dur = CastPayloadParser.formatHms(state.durationMs / 1000L)
                """
                <NrTracks>${if (lastCastUri.isEmpty()) 0 else 1}</NrTracks>
                <MediaDuration>$dur</MediaDuration>
                <CurrentURI>${CastXmlTemplates.escapeXml(lastCastUri)}</CurrentURI>
                <CurrentURIMetaData>${CastXmlTemplates.escapeXml(lastCastMeta)}</CurrentURIMetaData>
                <NextURI></NextURI>
                <NextURIMetaData></NextURIMetaData>
                <PlayMedium>NETWORK</PlayMedium>
                <RecordMedium>NOT_IMPLEMENTED</RecordMedium>
                <WriteStatus>NOT_IMPLEMENTED</WriteStatus>
                """.trimIndent()
            }

            actionName.equals("GetTransportSettings", ignoreCase = true) -> """
                <PlayMode>NORMAL</PlayMode>
                <RecQualityMode>NOT_IMPLEMENTED</RecQualityMode>
            """.trimIndent()

            actionName.equals("GetDeviceCapabilities", ignoreCase = true) -> """
                <PlayMedia>NETWORK</PlayMedia>
                <RecMedia>NOT_IMPLEMENTED</RecMedia>
                <RecQualityModes>NOT_IMPLEMENTED</RecQualityModes>
            """.trimIndent()

            actionName.equals("GetCurrentTransportActions", ignoreCase = true) ->
                "<Actions>Play,Pause,Stop,Seek</Actions>"

            actionName.equals("GetTransportInfo", ignoreCase = true) -> """
                <CurrentTransportState>${state.dlnaTransportState}</CurrentTransportState>
                <CurrentTransportStatus>OK</CurrentTransportStatus>
                <CurrentSpeed>1</CurrentSpeed>
            """.trimIndent()

            actionName.equals("GetPositionInfo", ignoreCase = true) -> {
                val dur = CastPayloadParser.formatHms(state.durationMs / 1000L)
                val pos = CastPayloadParser.formatHms(state.positionMs / 1000L)
                """
                <Track>1</Track>
                <TrackDuration>$dur</TrackDuration>
                <TrackMetaData>${CastXmlTemplates.escapeXml(lastCastMeta)}</TrackMetaData>
                <TrackURI>${CastXmlTemplates.escapeXml(lastCastUri)}</TrackURI>
                <RelTime>$pos</RelTime>
                <AbsTime>$pos</AbsTime>
                <RelCount>2147483647</RelCount>
                <AbsCount>2147483647</AbsCount>
                """.trimIndent()
            }

            actionName.equals("GetMute", ignoreCase = true) ->
                "<CurrentMute>0</CurrentMute>"

            actionName.equals("GetProtocolInfo", ignoreCase = true) -> """
                <Source></Source>
                <Sink>http-get:*:video/mp4:*,http-get:*:video/x-matroska:*,http-get:*:application/vnd.apple.mpegurl:*,http-get:*:application/dash+xml:*</Sink>
            """.trimIndent()

            actionName.equals("GetCurrentConnectionIDs", ignoreCase = true) ->
                "<ConnectionIDs>0</ConnectionIDs>"

            actionName.equals("GetVolume", ignoreCase = true) ->
                "<CurrentVolume>${getVolumePercent()}</CurrentVolume>"

            actionName.equals("Pause", ignoreCase = true) -> {
                dispatchOnMain { bridge?.onCastPause() }
                ""
            }

            actionName.equals("Play", ignoreCase = true) -> {
                dispatchOnMain { bridge?.onCastResume() }
                ""
            }

            actionName.equals("Stop", ignoreCase = true) -> {
                dispatchOnMain { bridge?.onCastStop() }
                ""
            }

            actionName.equals("SetVolume", ignoreCase = true) -> {
                val v = Regex("<DesiredVolume>(\\d+)</DesiredVolume>").find(body)
                    ?.groupValues?.getOrNull(1)?.toIntOrNull()
                if (v != null && v in 0..100) {
                    setVolumePercent(v)
                }
                ""
            }

            else -> ""
        }
        return CastXmlTemplates.buildSoapResponse(serviceType, actionName, bodyXml)
    }

    private fun handleSetAVTransportUri(soapBody: String, bridge: CastPlayerBridge?) {
        val rawUri = Regex("<CurrentURI[^>]*>(.*?)</CurrentURI>", RegexOption.DOT_MATCHES_ALL)
            .find(soapBody)?.groupValues?.getOrNull(1)?.let { CastPayloadParser.unescapeXml(it) }?.trim().orEmpty()
        val rawMeta = Regex("<CurrentURIMetaData[^>]*>(.*?)</CurrentURIMetaData>", RegexOption.DOT_MATCHES_ALL)
            .find(soapBody)?.groupValues?.getOrNull(1)?.let { CastPayloadParser.unescapeXml(it) }?.trim().orEmpty()

        lastCastUri = rawUri
        lastCastMeta = rawMeta

        CastDebugLog.log("CMD", "SetAVTransportURI uri=$rawUri")
        if (rawMeta.isNotEmpty()) {
            CastDebugLog.log("CMD", "SetAVTransportURI meta=${rawMeta.take(600)}")
        }

        // Extract <dc:title> and <upnp:longDescription> (which carries encrypted _nva_ext_!)
        val dcTitle = Regex("<dc:title[^>]*>(.*?)</dc:title>", RegexOption.DOT_MATCHES_ALL)
            .find(rawMeta)?.groupValues?.getOrNull(1)?.let { CastPayloadParser.unescapeXml(it) }?.trim().orEmpty()
        val longDesc = (Regex("<upnp:longDescription[^>]*>(.*?)</upnp:longDescription>", RegexOption.DOT_MATCHES_ALL)
            .find(rawMeta)
            ?: Regex("<longDescription[^>]*>(.*?)</longDescription>", RegexOption.DOT_MATCHES_ALL).find(rawMeta))
            ?.groupValues?.getOrNull(1)?.let { CastPayloadParser.unescapeXml(it) }?.trim().orEmpty()

        // 0. Primary path: decode Bilibili encrypted `_nva_ext_` from <upnp:longDescription> or CurrentURI
        var req: CastPlayRequest? = NvaExtDecoder.decode(longDesc, dcTitle)
            ?: NvaExtDecoder.decode(rawUri, dcTitle)

        // 1. Fallback: check for plaintext JSON object inside rawMeta or URL-decoded combined text
        val combined = "$rawUri\n$rawMeta"
        val decodedCombined = runCatching {
            URLDecoder.decode(combined, "UTF-8")
        }.getOrDefault(combined)

        if (req == null) {
            val jsonMatch = Regex("\\{[^{}]*(?:aid|bvid|cid|epId|epid|ep_id|roomId|room_id)[^{}]*\\}", RegexOption.IGNORE_CASE)
                .find(decodedCombined)
            if (jsonMatch != null) {
                val obj = CastPayloadParser.parseJsonObject(jsonMatch.value)
                if (obj.size() > 0) {
                    req = CastPayloadParser.parsePlayRequest(obj, jsonMatch.value)
                }
            }
        }

        // 2. Regex extraction for query params / XML tags / key=value pairs in decodedCombined
        if (req == null || (req!!.aid == 0L && req!!.bvid.isEmpty() && req!!.epId == 0L && req!!.roomId == 0L)) {
            fun findId(pattern: String): Long =
                Regex(pattern, RegexOption.IGNORE_CASE).find(decodedCombined)
                    ?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L

            val aid = findId("(?:aid|avid)[\"=:>\\s]+(\\d+)")
            val cid = findId("(?:cid)[\"=:>\\s]+(\\d+)")
            val epId = findId("(?:ep_id|epid)[\"=:>\\s]+(\\d+)")
            val seasonId = findId("(?:season_id|seasonId)[\"=:>\\s]+(\\d+)")
            val roomId = findId("(?:room_id|roomId)[\"=:>\\s]+(\\d+)")
            val bvid = Regex("(BV[0-9A-Za-z]{10})").find(decodedCombined)?.groupValues?.getOrNull(1).orEmpty()
            val startPos = findId("(?:start_pos|startPos|progress|seekTs)[\"=:>\\s]+(\\d+)")

            if (aid > 0L || bvid.isNotEmpty() || epId > 0L || roomId > 0L) {
                req = CastPlayRequest(
                    aid = aid,
                    bvid = bvid,
                    cid = cid,
                    epId = epId,
                    seasonId = seasonId,
                    roomId = roomId,
                    title = dcTitle,
                    startPosSec = if (startPos > 86400L * 10) startPos / 1000L else startPos,
                    rawJson = combined
                )
            }
        }

        val finalReq = req?.let {
            if (it.title.isEmpty() && dcTitle.isNotEmpty()) it.copy(title = dcTitle) else it
        }

        if (finalReq != null && (finalReq.aid > 0L || finalReq.bvid.isNotEmpty() || finalReq.epId > 0L || finalReq.roomId > 0L)) {
            CastDebugLog.log(
                "CMD",
                "SetAVTransportURI 解析成功: aid=${finalReq.aid} bvid=${finalReq.bvid} cid=${finalReq.cid} epId=${finalReq.epId} roomId=${finalReq.roomId} title=${finalReq.title}"
            )
            dispatchOnMain { bridge?.onCastPlay(finalReq) }
        } else {
            CastDebugLog.log("ERR", "SetAVTransportURI 未解析出视频ID，请查看上方 uri/meta 日志")
        }
    }

    private fun okJson(code: Int = 0, msg: String = "ok"): String =
        JsonObject().apply {
            addProperty("code", code)
            addProperty("message", msg)
        }.toString()
}
