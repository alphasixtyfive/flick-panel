package app.flickpanel.ha

import app.flickpanel.config.validIntercomStream
import okhttp3.HttpUrl

private const val proxyPath = "/api/webrtc/ws"

// The proxy authenticates the query too. Sign the same source we will send on the socket.
internal fun intercomRequestPath(stream: String): String {
    require(validIntercomStream(stream))
    return "$proxyPath?url=" + stream.replace(" ", "%20")
}

internal fun signedIntercomUrl(server: HttpUrl, signed: String, stream: String): HttpUrl? {
    if (!validIntercomStream(stream) || !signed.startsWith("$proxyPath?")) return null
    val endpoint = server.resolve(proxyPath.removePrefix("/")) ?: return null
    val result = server.resolve(signed.removePrefix("/")) ?: return null
    if (!endpoint.sameOrigin(result) || result.encodedPath != endpoint.encodedPath || result.fragment != null) return null
    val signature = result.queryParameterValues("authSig").singleOrNull()?.takeIf(String::isNotBlank) ?: return null
    val sources = result.queryParameterValues("url")
    if (sources.isNotEmpty() && sources.singleOrNull() != stream) return null
    // Never forward a server override, raw source or any other parameter from the response.
    return endpoint.newBuilder().addQueryParameter("url", stream).addQueryParameter("authSig", signature).build()
}
