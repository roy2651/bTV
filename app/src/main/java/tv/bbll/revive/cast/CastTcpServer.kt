package tv.bbll.revive.cast

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Locale
import java.util.UUID

class CastTcpServer(
    private val scope: CoroutineScope,
    private val preferredPort: Int = 38589,
    private val hostIpProvider: () -> String,
    private val friendlyNameProvider: () -> String,
    private val uuidProvider: () -> String,
    private val debugHtmlProvider: () -> String = { "<html><body>bTV Debug</body></html>" },
    private val onNvaCommand: (action: String, jsonPayload: String, clientIp: String) -> String,
    private val onSoapAction: (path: String, soapAction: String, body: String, clientIp: String) -> String
) {
    private val debugRouter = DebugHttpRouter(debugHtmlProvider)
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null

    val boundPort: Int
        get() = serverSocket?.localPort ?: 0

    fun start(): Int {
        stop()
        val ss = try {
            ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(preferredPort))
            }
        } catch (_: Exception) {
            ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(0))
            }
        }
        serverSocket = ss
        val port = ss.localPort
        CastDebugLog.listenPort = port
        CastDebugLog.log("HTTP", "TCP/NVA 服务已监听端口 $port")

        acceptJob = scope.launch(Dispatchers.IO) {
            while (isActive && !ss.isClosed) {
                val client = try {
                    ss.accept()
                } catch (_: Exception) {
                    break
                }
                launch(Dispatchers.IO) {
                    handleClient(client)
                }
            }
        }
        return port
    }

    fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    private fun handleClient(socket: Socket) {
        val clientIp = socket.inetAddress?.hostAddress.orEmpty()
        try {
            socket.soTimeout = 15_000
            val input = BufferedInputStream(socket.getInputStream())
            val output = socket.getOutputStream()

            val headerBytes = readUntilHeaderEnd(input) ?: return
            val headerText = String(headerBytes, Charsets.UTF_8)
            val lines = headerText.split("\r\n")
            val requestLine = lines.firstOrNull().orEmpty().trim()
            if (requestLine.isEmpty()) return

            val parts = requestLine.split(" ")
            val method = parts.getOrNull(0).orEmpty()
            val path = parts.getOrNull(1).orEmpty()
            val protocol = parts.getOrNull(2).orEmpty()

            val headers = LinkedHashMap<String, String>()
            for (i in 1 until lines.size) {
                val line = lines[i]
                val colon = line.indexOf(':')
                if (colon > 0) {
                    headers[line.substring(0, colon).trim().lowercase(Locale.US)] =
                        line.substring(colon + 1).trim()
                }
            }

            CastDebugLog.lastClientIp = clientIp

            // 1. NVA/1.0 SETUP handshake -> upgrade socket to persistent binary session
            if (method.equals("SETUP", ignoreCase = true) || protocol.startsWith("NVA/", ignoreCase = true)) {
                handleNvaSession(socket, input, output, requestLine, headers, clientIp)
                return
            }

            if (headers["expect"]?.contains("100-continue", ignoreCase = true) == true) {
                output.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray(Charsets.UTF_8))
                output.flush()
            }

            // 2. Standard HTTP / UPnP XML / SOAP / Debug web page
            val contentLength = headers["content-length"]?.toIntOrNull()?.coerceIn(0, 2 * 1024 * 1024) ?: 0
            val bodyBytes = if (contentLength > 0) readExact(input, contentLength) else ByteArray(0)
            val bodyStr = String(bodyBytes, Charsets.UTF_8)

            val pathOnly = path.substringBefore('?')
            val queryParams = DebugHttpRouter.parseQueryParams(path.substringAfter('?', ""))

            CastDebugLog.httpRequestCount.incrementAndGet()
            if (!pathOnly.startsWith("/debug") && !pathOnly.startsWith("/logs")) {
                CastDebugLog.log(
                    "HTTP",
                    "$clientIp $method $path (len=$contentLength, soap=${headers["soapaction"].orEmpty()})"
                )
            }

            val debugReply = debugRouter.route(pathOnly, queryParams)
            if (debugReply != null) {
                writeHttpResponse(output, 200, "OK", debugReply.contentType, debugReply.body)
                return
            }

            when {
                pathOnly == "/description.xml" -> {
                    val xml = CastXmlTemplates.buildDescriptionXml(
                        friendlyName = friendlyNameProvider(),
                        uuid = uuidProvider(),
                        hostIp = hostIpProvider(),
                        port = boundPort
                    )
                    writeHttpResponse(output, 200, "OK", "text/xml; charset=utf-8", xml)
                }

                pathOnly == "/dlna/NirvanaControl.xml" -> {
                    writeHttpResponse(output, 200, "OK", "text/xml; charset=utf-8", CastXmlTemplates.nirvanaScpdXml())
                }

                pathOnly == "/dlna/AVTransport.xml" -> {
                    writeHttpResponse(output, 200, "OK", "text/xml; charset=utf-8", CastXmlTemplates.avTransportScpdXml())
                }

                pathOnly == "/dlna/RenderingControl.xml" -> {
                    writeHttpResponse(output, 200, "OK", "text/xml; charset=utf-8", CastXmlTemplates.renderingControlScpdXml())
                }

                pathOnly == "/dlna/ConnectionManager.xml" -> {
                    writeHttpResponse(output, 200, "OK", "text/xml; charset=utf-8", CastXmlTemplates.connectionManagerScpdXml())
                }

                pathOnly.startsWith("/dlna/") && pathOnly.endsWith(".xml") -> {
                    writeHttpResponse(output, 200, "OK", "text/xml; charset=utf-8", CastXmlTemplates.minimalScpdXml())
                }

                method.equals("POST", ignoreCase = true) -> {
                    val soapAction = headers["soapaction"].orEmpty().trim('"')
                    CastDebugLog.log("SOAP", "$path action=$soapAction body=${bodyStr.take(4096)}")
                    val respXml = onSoapAction(path, soapAction, bodyStr, clientIp)
                    writeHttpResponse(output, 200, "OK", "text/xml; charset=utf-8", respXml)
                }

                method.equals("SUBSCRIBE", ignoreCase = true) -> {
                    val sid = "uuid:${UUID.randomUUID()}"
                    val resp = "HTTP/1.1 200 OK\r\n" +
                        "SID: $sid\r\n" +
                        "TIMEOUT: Second-1800\r\n" +
                        "Content-Length: 0\r\n" +
                        "Connection: close\r\n\r\n"
                    output.write(resp.toByteArray(Charsets.UTF_8))
                    output.flush()
                }

                else -> {
                    CastDebugLog.log("HTTP", "未匹配请求: $method $path headers=$headers")
                    writeHttpResponse(output, 200, "OK", "text/plain; charset=utf-8", "OK")
                }
            }
        } catch (e: Exception) {
            CastDebugLog.log("ERR", "TCP($clientIp) 异常: ${e.javaClass.simpleName}: ${e.message}")
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun handleNvaSession(
        socket: Socket,
        input: BufferedInputStream,
        output: OutputStream,
        requestLine: String,
        headers: Map<String, String>,
        clientIp: String
    ) {
        val sessionId = headers["session"]?.takeIf { it.isNotEmpty() } ?: UUID.randomUUID().toString()
        val cseq = headers["cseq"] ?: "1"
        CastDebugLog.nvaSessionCount.incrementAndGet()
        CastDebugLog.activeSessionId = sessionId
        CastDebugLog.log("NVA-IN", "握手 $clientIp: $requestLine | headers=$headers")

        val handshakeResp = buildString {
            append("NVA/1.0 200 OK\r\n")
            append("CSeq: $cseq\r\n")
            append("Session: $sessionId\r\n")
            append("NvaVersion: 1\r\n")
            append("Content-Length: 0\r\n")
            append("\r\n")
        }
        output.write(handshakeResp.toByteArray(Charsets.UTF_8))
        output.flush()
        CastDebugLog.log("NVA-OUT", "握手成功回复 Session=$sessionId")

        // Switch to long-lived timeout for persistent control channel
        socket.soTimeout = 60_000
        val dataIn = DataInputStream(input)
        while (!socket.isClosed) {
            val frame = try {
                NvaCodec.readFrame(dataIn)
            } catch (_: java.net.SocketTimeoutException) {
                continue
            } catch (e: Exception) {
                CastDebugLog.log("NVA-IN", "会话断开($clientIp): ${e.javaClass.simpleName}: ${e.message}")
                break
            } ?: break

            CastDebugLog.nvaFrameCount.incrementAndGet()
            when (frame.opcode) {
                NvaCodec.OP_HEARTBEAT_REQ -> {
                    val pong = NvaCodec.encodeHeartbeatPong(frame.seqId)
                    output.write(pong)
                    output.flush()
                }

                NvaCodec.OP_CLIENT_CMD -> {
                    val action = frame.action
                    val payload = frame.jsonPayload
                    CastDebugLog.lastCommand = action
                    CastDebugLog.log(
                        "NVA-IN",
                        "CMD seq=${frame.seqId} action=$action args=${frame.args} hex=${frame.rawHex}"
                    )
                    val respJson = onNvaCommand(action, payload, clientIp)
                    val respBytes = NvaCodec.encodeResponse(frame.seqId, respJson)
                    output.write(respBytes)
                    output.flush()
                    CastDebugLog.log("NVA-OUT", "RESP seq=${frame.seqId} action=$action body=$respJson")
                }

                else -> {
                    CastDebugLog.log(
                        "NVA-IN",
                        "未知帧 op=0x${frame.opcode.toString(16)} seq=${frame.seqId} hex=${frame.rawHex}"
                    )
                }
            }
        }
        if (CastDebugLog.activeSessionId == sessionId) {
            CastDebugLog.activeSessionId = ""
        }
    }

    private fun readUntilHeaderEnd(input: BufferedInputStream): ByteArray? {
        val out = ByteArrayOutputStream()
        var matched = 0
        while (out.size() < 64 * 1024) {
            val b = input.read()
            if (b < 0) {
                return if (out.size() == 0) null else out.toByteArray()
            }
            out.write(b)
            matched = when (matched) {
                0 -> if (b == '\r'.code) 1 else 0
                1 -> if (b == '\n'.code) 2 else if (b == '\r'.code) 1 else 0
                2 -> if (b == '\r'.code) 3 else 0
                3 -> if (b == '\n'.code) 4 else if (b == '\r'.code) 1 else 0
                else -> 0
            }
            if (matched == 4) break
        }
        return out.toByteArray()
    }

    private fun readExact(input: BufferedInputStream, length: Int): ByteArray {
        val buf = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val n = input.read(buf, offset, length - offset)
            if (n < 0) break
            offset += n
        }
        return if (offset == length) buf else buf.copyOf(offset)
    }

    private fun writeHttpResponse(
        output: OutputStream,
        code: Int,
        reason: String,
        contentType: String,
        body: String
    ) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val header = "HTTP/1.1 $code $reason\r\n" +
            "Content-Type: $contentType\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Access-Control-Allow-Origin: *\r\n" +
            "Connection: close\r\n\r\n"
        output.write(header.toByteArray(Charsets.UTF_8))
        output.write(bytes)
        output.flush()
    }
}
