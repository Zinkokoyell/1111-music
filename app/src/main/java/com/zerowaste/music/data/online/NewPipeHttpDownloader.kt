package com.zerowaste.music.data.online

import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class NewPipeHttpDownloader : Downloader() {

    @Throws(IOException::class, ReCaptchaException::class)
    override fun execute(request: Request): Response {
        val httpMethod = request.httpMethod()
        val url = request.url()
        val headers = request.headers()
        val dataToSend = request.dataToSend()

        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = httpMethod
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            instanceFollowRedirects = true
            if (!hasUserAgentHeader(headers)) {
                setRequestProperty("User-Agent", DEFAULT_USER_AGENT)
            }
            headers.forEach { (key, values) ->
                values.forEachIndexed { index, value ->
                    if (index == 0) setRequestProperty(key, value) else addRequestProperty(key, value)
                }
            }
            if (dataToSend != null) {
                doOutput = true
                outputStream.use { it.write(dataToSend) }
            }
        }

        val responseCode = connection.responseCode
        if (responseCode == 429) {
            connection.disconnect()
            throw ReCaptchaException("reCaptcha Challenge requested", url)
        }

        val responseMessage = connection.responseMessage.orEmpty()
        val responseStream = if (responseCode in 200..299) {
            connection.inputStream
        } else {
            connection.errorStream
        }
        val responseBody = responseStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        val latestUrl = connection.url?.toString() ?: url
        val responseHeaders = connection.headerFields
            .filterKeys { it != null }
            .mapKeys { it.key!! }

        connection.disconnect()
        return Response(responseCode, responseMessage, responseHeaders, responseBody, latestUrl)
    }

    companion object {
        const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 20_000

        internal fun hasUserAgentHeader(headers: Map<String, List<String>>): Boolean =
            headers.entries.any { (key, values) ->
                key.equals("User-Agent", ignoreCase = true) && values.any { it.isNotBlank() }
            }
    }
}
