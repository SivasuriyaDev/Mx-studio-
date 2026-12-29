package com.mxstudio.player.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.mxstudio.player.model.ConnectionDiagnosticResult
import com.mxstudio.player.model.ConnectivityLogEntry
import com.mxstudio.player.model.ConnectivitySettings
import com.mxstudio.player.model.DnsProtocol
import com.mxstudio.player.model.DnsProviderHealth
import com.mxstudio.player.model.DnsProviderId
import com.mxstudio.player.model.WebsiteHealthRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.ConnectionSpec
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Response
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.net.URLEncoder
import java.net.UnknownHostException
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

object ConnectivityRepository {

    const val BROWSER_UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    const val DESKTOP_BROWSER_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36"

    private const val PREFS_NAME = "mx_connectivity_prefs_v2"
    private const val KEY_SETTINGS_JSON = "settings_json"
    private const val MAX_LOG_ENTRIES = 80

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
    }

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var cachedSettings: ConnectivitySettings = ConnectivitySettings()

    private val logs = CopyOnWriteArrayList<ConnectivityLogEntry>()
    private val healthRecords = ConcurrentHashMap<String, WebsiteHealthRecord>()
    private val dnsCache = ConcurrentHashMap<String, Pair<List<InetAddress>, Long>>()

    private val directTlsClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    private val sharedCookieJar = object : CookieJar {
        private val store = ConcurrentHashMap<String, MutableList<Cookie>>()

        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            if (cookies.isEmpty()) return
            val host = url.host.lowercase(Locale.US)
            val list = store.getOrPut(host) { CopyOnWriteArrayList() }
            val now = System.currentTimeMillis()
            for (c in cookies) {
                list.removeAll { it.name == c.name && it.domain == c.domain && it.path == c.path }
                if (c.expiresAt > now) {
                    list.add(c)
                }
            }
            if (store.size > 250) {
                store.clear()
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            val now = System.currentTimeMillis()
            val byName = LinkedHashMap<String, Cookie>()
            val reqHost = url.host.lowercase(Locale.US)
            for ((domain, cookies) in store) {
                if (reqHost == domain || reqHost.endsWith(".$domain")) {
                    for (c in cookies) {
                        if (c.expiresAt > now && c.matches(url)) {
                            byName[c.name] = c
                        }
                    }
                }
            }
            // Merge any WebView CookieManager cookies (e.g. Cloudflare cf_clearance or NetMirror CDN auth cookies)
            runCatching {
                val raw = android.webkit.CookieManager.getInstance().getCookie(url.toString())
                if (!raw.isNullOrBlank()) {
                    for (pair in raw.split(';')) {
                        val eq = pair.indexOf('=')
                        if (eq > 0) {
                            val name = pair.substring(0, eq).trim()
                            val value = pair.substring(eq + 1).trim()
                            if (name.isNotEmpty() && name !in byName) {
                                Cookie.parse(url, "$name=$value")?.let { parsed ->
                                    byName[name] = parsed
                                }
                            }
                        }
                    }
                }
            }
            return byName.values.toList()
        }
    }

    private val customDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            return if (hostname == "127.0.0.1" || hostname.equals("localhost", true) || hostname == "::1") {
                Dns.SYSTEM.lookup(hostname)
            } else {
                resolveForOkHttp(hostname)
            }
        }
    }

    private val ssrfRedirectGuard = okhttp3.Interceptor { chain ->
        val request = chain.request()
        val initialHost = request.url.host.lowercase(Locale.US)
        val startedLoopback = initialHost == "127.0.0.1" || initialHost == "localhost" || initialHost == "::1"
        val response = chain.proceed(request)
        if (!startedLoopback && response.isRedirect) {
            val location = response.header("Location")
            if (!location.isNullOrBlank()) {
                val resolved = request.url.resolve(location)
                if (resolved != null && !isPublicHttpUrl(resolved.toString())) {
                    response.close()
                    throw IOException("Blocked redirect to non-public address")
                }
            }
        }
        response
    }

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .dns(customDns)
        .cookieJar(sharedCookieJar)
        .addNetworkInterceptor(ssrfRedirectGuard)
        .followRedirects(true)
        .followSslRedirects(true)
        .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS))
        .build()

    val manualClient: OkHttpClient = client.newBuilder()
        .cookieJar(CookieJar.NO_COOKIES)
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    val streamClient: OkHttpClient = client.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS, ConnectionSpec.COMPATIBLE_TLS, ConnectionSpec.CLEARTEXT))
        .build()

    private val imageHeaderInterceptor = okhttp3.Interceptor { chain ->
        val original = chain.request()
        val host = original.url.host.lowercase(Locale.US)
        val builder = original.newBuilder()
        if (original.header("User-Agent").isNullOrBlank()) {
            builder.header("User-Agent", DESKTOP_BROWSER_UA)
        }
        if (original.header("Accept").isNullOrBlank()) {
            builder.header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
        }
        if (original.header("Referer").isNullOrBlank()) {
            val inferredReferer = when {
                "imdb.com" in host || "media-imdb.com" in host || "media-amazon.com" in host -> "https://www.imdb.com/"
                "tmdb.org" in host -> "https://www.themoviedb.org/"
                "tamilblasters" in host || "tamilmv" in host || "moviesda" in host ||
                    "isaidub" in host || "kuttymovies" in host || "aoneroom" in host ||
                    "netmirror" in host || "netfree" in host -> "https://${original.url.host}/"
                else -> null
            }
            if (inferredReferer != null) {
                builder.header("Referer", inferredReferer)
            }
        }
        chain.proceed(builder.build())
    }

    val imageClient: OkHttpClient = client.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .addInterceptor(imageHeaderInterceptor)
        .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS, ConnectionSpec.COMPATIBLE_TLS, ConnectionSpec.CLEARTEXT))
        .build()

    fun init(context: Context) {
        appContext = context.applicationContext
        getSettings()
    }

    fun getSettings(): ConnectivitySettings {
        val ctx = appContext ?: return cachedSettings
        val raw = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_SETTINGS_JSON, null)
        if (!raw.isNullOrBlank()) {
            runCatching { json.decodeFromString<ConnectivitySettings>(raw) }
                .onSuccess {
                    cachedSettings = it
                    return it
                }
        }
        return cachedSettings
    }

    fun updateSettings(next: ConnectivitySettings): ConnectivitySettings {
        val sanitized = next.copy(
            dnsTimeoutMs = next.dnsTimeoutMs.coerceIn(1000, 15000),
            connectionTimeoutMs = next.connectionTimeoutMs.coerceIn(2000, 30000),
            retryCount = next.retryCount.coerceIn(0, 5),
            monitoredWebsites = next.monitoredWebsites.filter { isPublicHttpUrl(it) }.take(12)
        )
        cachedSettings = sanitized
        appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            ?.edit()
            ?.putString(KEY_SETTINGS_JSON, json.encodeToString(sanitized))
            ?.apply()
        dnsCache.clear()
        addLog("info", "settings", null, "ok", "DNS=${sanitized.preferredDnsProvider.label} (${sanitized.dnsProtocol.wire.uppercase(Locale.US)})")
        return sanitized
    }

    fun isNetworkAvailable(): Boolean {
        val ctx = appContext ?: return true
        return runCatching {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
            val active = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(active) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }.getOrDefault(true)
    }

    fun sanitizeUrl(rawUrl: String): String {
        return rawUrl.trim()
            .replace(" ", "%20")
            .replace("[", "%5B")
            .replace("]", "%5D")
            .replace("|", "%7C")
            .replace("{", "%7B")
            .replace("}", "%7D")
            .replace("^", "%5E")
    }

    private val HEADER_NAME_RE = Regex("^[A-Za-z0-9-]+$")
    private val IPV4_LITERAL_RE = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$")
    private val OBFUSCATED_IP_RE = Regex("^(0x[0-9a-fA-F]+|\\d+)$")

    fun isPublicHttpUrl(rawUrl: String?): Boolean {
        if (rawUrl.isNullOrBlank()) return false
        val trimmed = sanitizeUrl(rawUrl)
        if (!trimmed.startsWith("http://", true) && !trimmed.startsWith("https://", true)) return false
        return runCatching {
            val uri = URI.create(trimmed)
            if (!uri.userInfo.isNullOrEmpty()) return false
            val rawHost = uri.host?.lowercase(Locale.US)?.trim() ?: return false
            val host = rawHost.removePrefix("[").removeSuffix("]")
            if (host.isEmpty()) return false
            if (host == "localhost" || host == "0.0.0.0" || host == "::" || host == "::1" || host == "0:0:0:0:0:0:0:1") return false
            if (host.endsWith(".local") || host.endsWith(".internal") || host.endsWith(".localhost")) return false
            if (OBFUSCATED_IP_RE.matches(host)) return false
            if (host.contains(':')) {
                // Reject IPv6 private, link-local, loopback, multicast, and IPv4-mapped private addresses
                val addr = InetAddress.getByName(host)
                if (isPrivateOrReservedInetAddress(addr)) return false
                if (host.startsWith("::ffff:")) {
                    val mapped = host.removePrefix("::ffff:")
                    if (mapped.contains('.')) {
                        val mAddr = InetAddress.getByName(mapped)
                        if (isPrivateOrReservedInetAddress(mAddr)) return false
                    }
                }
            } else {
                val m = IPV4_LITERAL_RE.matchEntire(host)
                if (m != null) {
                    val octets = m.groupValues.drop(1).map { it.toIntOrNull() ?: return false }
                    if (octets.any { it !in 0..255 }) return false
                    val a = octets[0]
                    val b = octets[1]
                    if (a == 0 || a == 10 || a == 127 || a >= 224) return false
                    if (a == 169 && b == 254) return false
                    if (a == 172 && b in 16..31) return false
                    if (a == 192 && b == 168) return false
                    if (a == 100 && b in 64..127) return false
                }
            }
            true
        }.getOrDefault(false)
    }

    private fun isPrivateOrReservedInetAddress(addr: InetAddress?): Boolean {
        if (addr == null) return true
        if (addr.isAnyLocalAddress || addr.isLoopbackAddress || addr.isLinkLocalAddress ||
            addr.isSiteLocalAddress || addr.isMulticastAddress
        ) return true
        if (addr is Inet4Address) {
            val b = addr.address
            val a = b[0].toInt() and 0xff
            val c = b[1].toInt() and 0xff
            if (a == 0 || a == 10 || a == 127) return true
            if (a == 169 && c == 254) return true
            if (a == 172 && c in 16..31) return true
            if (a == 192 && c == 168) return true
            if (a == 100 && c in 64..127) return true
        } else if (addr is Inet6Address) {
            val b = addr.address
            val first = b[0].toInt() and 0xff
            if ((first and 0xfe) == 0xfc) return true
            if (first == 0xfe && (b[1].toInt() and 0xc0) == 0x80) return true
        }
        return false
    }

    fun resolveForOkHttp(hostname: String): List<InetAddress> {
        val clean = hostname.trim().lowercase(Locale.US)
        if (clean.isEmpty()) throw UnknownHostException("Empty hostname")
        val settings = getSettings()
        if (!settings.masterEnabled || settings.preferredDnsProvider == DnsProviderId.SYSTEM) {
            return Dns.SYSTEM.lookup(clean)
        }

        dnsCache[clean]?.let { (addrs, exp) ->
            if (exp > System.currentTimeMillis()) return addrs
        }

        val timeoutMs = settings.dnsTimeoutMs
        var resolved: List<InetAddress> = when (settings.dnsProtocol) {
            DnsProtocol.DOT -> queryDot(clean, settings.preferredDnsProvider, timeoutMs)
            DnsProtocol.DOH -> queryDoh(clean, settings.preferredDnsProvider, timeoutMs)
            DnsProtocol.SYSTEM -> emptyList()
        }

        // Try secondary encrypted DoH providers BEFORE falling back to System DNS (avoids ISP sinkhole IPs)
        if (resolved.isEmpty() && settings.dnsFallbackEnabled) {
            resolved = queryDoh(clean, settings.dnsFallbackProvider, timeoutMs)
            if (resolved.isEmpty() && settings.dnsFallbackProvider != DnsProviderId.GOOGLE) {
                resolved = queryDoh(clean, DnsProviderId.GOOGLE, timeoutMs)
            }
            if (resolved.isEmpty() && settings.dnsFallbackProvider != DnsProviderId.CLOUDFLARE) {
                resolved = queryDoh(clean, DnsProviderId.CLOUDFLARE, timeoutMs)
            }
        }

        if (resolved.isEmpty()) {
            resolved = runCatching {
                InetAddress.getAllByName(clean).filter { !isPrivateOrReservedInetAddress(it) }
            }.getOrDefault(emptyList())
        }

        if (resolved.isEmpty()) {
            throw UnknownHostException("DNS resolution failed for $clean")
        }
        if (dnsCache.size > 200) dnsCache.clear()
        dnsCache[clean] = resolved to (System.currentTimeMillis() + 5 * 60_000L)
        return resolved
    }

    private fun queryDoh(hostname: String, provider: DnsProviderId, timeoutMs: Int): List<InetAddress> {
        val out = mutableListOf<InetAddress>()
        runCatching {
            val encHost = URLEncoder.encode(hostname, "UTF-8")
            val url = when (provider) {
                DnsProviderId.GOOGLE -> "https://8.8.8.8/resolve?name=$encHost&type=A"
                DnsProviderId.QUAD9 -> "https://9.9.9.9:5053/dns-query?name=$encHost&type=A"
                DnsProviderId.ADGUARD -> "https://94.140.14.14/dns-query?name=$encHost&type=A"
                else -> "https://1.1.1.1/dns-query?name=$encHost&type=A"
            }
            val http = directTlsClient.newBuilder()
                .connectTimeout(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
                .readTimeout(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
                .build()
            val req = Request.Builder().url(url).header("Accept", "application/dns-json").build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use
                val bodyStr = resp.body?.string() ?: return@use
                val ans = JSONObject(bodyStr).optJSONArray("Answer") ?: return@use
                for (i in 0 until ans.length()) {
                    val rec = ans.optJSONObject(i) ?: continue
                    if (rec.optInt("type") != 1) continue
                    val ip = rec.optString("data", "").trim()
                    if (ip.isNotEmpty()) {
                        val addr = InetAddress.getByName(ip)
                        if (!isPrivateOrReservedInetAddress(addr) && addr !in out) {
                            out.add(addr)
                        }
                    }
                }
            }
        }
        return out
    }

    private fun queryDot(hostname: String, provider: DnsProviderId, timeoutMs: Int): List<InetAddress> {
        val out = mutableListOf<InetAddress>()
        val (dotIp, dotSni) = when (provider) {
            DnsProviderId.GOOGLE -> "8.8.8.8" to "dns.google"
            DnsProviderId.QUAD9 -> "9.9.9.9" to "dns.quad9.net"
            DnsProviderId.ADGUARD -> "94.140.14.14" to "dns.adguard-dns.com"
            else -> "1.1.1.1" to "cloudflare-dns.com"
        }
        runCatching {
            val wire = buildDnsWireQuery(hostname)
            val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
            (factory.createSocket() as SSLSocket).use { sock ->
                val params = sock.sslParameters
                params.serverNames = listOf(SNIHostName(dotSni))
                sock.sslParameters = params
                val supported = sock.supportedProtocols.toSet()
                val modernProtocols = listOf("TLSv1.3", "TLSv1.2").filter { it in supported }
                if (modernProtocols.isNotEmpty()) {
                    sock.enabledProtocols = modernProtocols.toTypedArray()
                }
                sock.connect(InetSocketAddress(dotIp, 853), timeoutMs)
                sock.soTimeout = timeoutMs
                sock.startHandshake()
                if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(dotSni, sock.session)) {
                    throw SSLPeerUnverifiedException("DoT certificate mismatch for $dotSni")
                }
                val dos = DataOutputStream(sock.getOutputStream())
                dos.writeShort(wire.size)
                dos.write(wire)
                dos.flush()

                val dis = DataInputStream(sock.getInputStream())
                val respLen = dis.readUnsignedShort()
                if (respLen in 13..4096) {
                    val resp = ByteArray(respLen)
                    dis.readFully(resp)
                    for (ip in parseDnsWireARecords(resp)) {
                        val addr = InetAddress.getByName(ip)
                        if (!isPrivateOrReservedInetAddress(addr) && addr !in out) {
                            out.add(addr)
                        }
                    }
                }
            }
        }
        return out
    }

    private fun buildDnsWireQuery(domain: String): ByteArray {
        val baos = ByteArrayOutputStream()
        val dos = DataOutputStream(baos)
        dos.writeShort(0x1337)
        dos.writeShort(0x0100)
        dos.writeShort(1)
        dos.writeShort(0)
        dos.writeShort(0)
        dos.writeShort(0)
        for (label in domain.split('.')) {
            val b = label.toByteArray(StandardCharsets.US_ASCII)
            dos.writeByte(b.size)
            dos.write(b)
        }
        dos.writeByte(0)
        dos.writeShort(1)
        dos.writeShort(1)
        return baos.toByteArray()
    }

    private fun parseDnsWireARecords(pkt: ByteArray): List<String> {
        val ips = mutableListOf<String>()
        if (pkt.size < 12) return ips
        val qd = ((pkt[4].toInt() and 0xff) shl 8) or (pkt[5].toInt() and 0xff)
        val an = ((pkt[6].toInt() and 0xff) shl 8) or (pkt[7].toInt() and 0xff)
        var off = 12
        for (i in 0 until qd) {
            if (off >= pkt.size) break
            while (off < pkt.size) {
                val len = pkt[off].toInt() and 0xff
                if (len == 0) { off++; break }
                if ((len and 0xc0) == 0xc0) { off += 2; break }
                off += 1 + len
            }
            off += 4
        }
        for (a in 0 until an) {
            if (off + 10 > pkt.size) break
            while (off < pkt.size) {
                val len = pkt[off].toInt() and 0xff
                if (len == 0) { off++; break }
                if ((len and 0xc0) == 0xc0) { off += 2; break }
                off += 1 + len
            }
            if (off + 10 > pkt.size) break
            val type = ((pkt[off].toInt() and 0xff) shl 8) or (pkt[off + 1].toInt() and 0xff)
            val rdLen = ((pkt[off + 8].toInt() and 0xff) shl 8) or (pkt[off + 9].toInt() and 0xff)
            off += 10
            if (off + rdLen > pkt.size) break
            if (type == 1 && rdLen == 4) {
                ips.add("${pkt[off].toInt() and 0xff}.${pkt[off + 1].toInt() and 0xff}.${pkt[off + 2].toInt() and 0xff}.${pkt[off + 3].toInt() and 0xff}")
            }
            off += rdLen
        }
        return ips
    }

    suspend fun checkAllDnsProviders(protocol: DnsProtocol): List<DnsProviderHealth> = withContext(Dispatchers.IO) {
        val list = listOf(DnsProviderId.SYSTEM, DnsProviderId.CLOUDFLARE, DnsProviderId.GOOGLE, DnsProviderId.QUAD9, DnsProviderId.ADGUARD)
        list.map { prov ->
            val t0 = System.currentTimeMillis()
            val addrs = when {
                prov == DnsProviderId.SYSTEM -> runCatching {
                    InetAddress.getAllByName("example.com").filter { !isPrivateOrReservedInetAddress(it) }
                }.getOrDefault(emptyList())
                protocol == DnsProtocol.DOT -> queryDot("example.com", prov, 3500)
                else -> queryDoh("example.com", prov, 3500)
            }
            DnsProviderHealth(
                provider = prov,
                reachable = addrs.isNotEmpty(),
                latencyMs = maxOf(1L, System.currentTimeMillis() - t0),
                error = if (addrs.isEmpty()) "No public IP returned" else null
            )
        }
    }

    suspend fun diagnoseUrl(rawUrl: String): ConnectionDiagnosticResult = withContext(Dispatchers.IO) {
        val trimmed = rawUrl.trim()
        val t0 = System.currentTimeMillis()
        if (!isPublicHttpUrl(trimmed)) {
            return@withContext ConnectionDiagnosticResult(trimmed, false, error = "Invalid or non-public URL")
        }
        if (!isNetworkAvailable()) {
            return@withContext ConnectionDiagnosticResult(trimmed, false, error = "No active internet connection")
        }
        val host = runCatching { URI.create(trimmed).host }.getOrNull().orEmpty()
        val addrs = runCatching { resolveForOkHttp(host) }.getOrDefault(emptyList())
        if (addrs.isEmpty()) {
            addLog("warn", "diagnostic", trimmed, "dns_error", "DNS resolution failed for $host")
            return@withContext ConnectionDiagnosticResult(trimmed, false, suspectedIspBlock = true, error = "DNS resolution failed")
        }

        val req = Request.Builder().url(trimmed).head().header("User-Agent", BROWSER_UA).build()
        return@withContext try {
            client.newCall(req).execute().use { resp ->
                val ok = resp.code in 200..399
                val latency = maxOf(1L, System.currentTimeMillis() - t0)
                val settings = getSettings()
                addLog(if (ok) "info" else "warn", "diagnostic", trimmed, if (ok) "ok" else "http_${resp.code}", "HTTP ${resp.code} (${latency}ms)")
                ConnectionDiagnosticResult(
                    url = trimmed,
                    reachable = ok,
                    httpCode = resp.code,
                    latencyMs = latency,
                    resolvedVia = "${settings.preferredDnsProvider.label} (${settings.dnsProtocol.wire.uppercase(Locale.US)})",
                    resolvedIps = addrs.mapNotNull { it.hostAddress },
                    suspectedIspBlock = !ok && resp.code in listOf(403, 451)
                )
            }
        } catch (e: Exception) {
            val msg = e.message ?: "Connection failed"
            addLog("error", "diagnostic", trimmed, "error", msg)
            ConnectionDiagnosticResult(
                url = trimmed,
                reachable = false,
                latencyMs = maxOf(1L, System.currentTimeMillis() - t0),
                resolvedIps = addrs.mapNotNull { it.hostAddress },
                suspectedIspBlock = msg.contains("reset", true) || msg.contains("timed out", true),
                error = msg
            )
        }
    }

    suspend fun runHealthSweep(): List<WebsiteHealthRecord> = withContext(Dispatchers.IO) {
        val targets = getSettings().monitoredWebsites
        targets.map { url ->
            val diag = diagnoseUrl(url)
            val rec = WebsiteHealthRecord(
                url = url,
                status = if (diag.reachable) "healthy" else "down",
                httpCode = diag.httpCode,
                latencyMs = diag.latencyMs,
                checkedAt = System.currentTimeMillis(),
                error = diag.error
            )
            healthRecords[url] = rec
            rec
        }
    }

    fun getHealthRecordsSnapshot(): List<WebsiteHealthRecord> {
        return getSettings().monitoredWebsites.map { url ->
            healthRecords[url] ?: WebsiteHealthRecord(url = url, status = "unknown")
        }
    }

    fun getLogs(): List<ConnectivityLogEntry> = logs.toList()

    fun clearLogs() {
        logs.clear()
    }

    fun addLog(level: String, category: String, target: String?, status: String, message: String) {
        val entry = ConnectivityLogEntry(
            id = System.nanoTime(),
            timestamp = System.currentTimeMillis(),
            level = level,
            category = category,
            target = target,
            status = status,
            message = message
        )
        logs.add(0, entry)
        while (logs.size > MAX_LOG_ENTRIES) {
            logs.removeAt(logs.lastIndex)
        }
    }

    @Throws(IOException::class)
    fun getText(url: String, extraHeaders: Map<String, String> = emptyMap(), timeoutMs: Int = 12_000): String {
        val safeUrl = sanitizeUrl(url)
        if (!isPublicHttpUrl(safeUrl)) throw IOException("Blocked non-public URL")
        val http = if (timeoutMs > 0 && timeoutMs != 20_000) {
            client.newBuilder()
                .readTimeout(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
                .connectTimeout(minOf(timeoutMs, 12_000).toLong(), TimeUnit.MILLISECONDS)
                .build()
        } else {
            client
        }
        val rb = Request.Builder()
            .url(safeUrl)
            .header("User-Agent", DESKTOP_BROWSER_UA)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,application/json,*/*;q=0.8")
            .header("Accept-Language", "en-US,en;q=0.9")
            .header("Sec-Fetch-Dest", "document")
            .header("Sec-Fetch-Mode", "navigate")
            .header("Sec-Fetch-Site", "none")
            .header("Upgrade-Insecure-Requests", "1")
        extraHeaders.forEach { (k, v) ->
            val name = k.trim()
            val clean = sanitizeHeaderValue(v)
            if (HEADER_NAME_RE.matches(name) && clean.isNotEmpty()) rb.header(name, clean)
        }
        http.newCall(rb.build()).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code} for $safeUrl")
            return resp.body?.string().orEmpty()
        }
    }

    fun getAppContextOrNull(): Context? = appContext

    @Throws(IOException::class)
    fun postJson(url: String, jsonPayload: String, extraHeaders: Map<String, String> = emptyMap(), timeoutMs: Int = 10_000): String {
        val safeUrl = sanitizeUrl(url)
        if (!isPublicHttpUrl(safeUrl)) throw IOException("Blocked non-public URL")
        val http = client.newBuilder().readTimeout(timeoutMs.toLong(), TimeUnit.MILLISECONDS).build()
        val body = jsonPayload.toRequestBody("application/json; charset=utf-8".toMediaType())
        val rb = Request.Builder()
            .url(safeUrl)
            .post(body)
            .header("User-Agent", BROWSER_UA)
            .header("Accept", "application/json, */*")
        extraHeaders.forEach { (k, v) ->
            val name = k.trim()
            val clean = sanitizeHeaderValue(v)
            if (HEADER_NAME_RE.matches(name) && clean.isNotEmpty()) rb.header(name, clean)
        }
        http.newCall(rb.build()).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code} for $safeUrl")
            return resp.body?.string().orEmpty()
        }
    }

    @Throws(IOException::class)
    fun executeManualRequest(
        method: String,
        url: String,
        headers: Map<String, String> = emptyMap(),
        formBody: String? = null,
        timeoutMs: Int = 9000
    ): Response {
        val safeUrl = sanitizeUrl(url)
        if (!isPublicHttpUrl(safeUrl)) throw IOException("Blocked non-public URL")
        val http = manualClient.newBuilder()
            .readTimeout(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
            .connectTimeout(minOf(timeoutMs, 10_000).toLong(), TimeUnit.MILLISECONDS)
            .build()
        val rb = Request.Builder()
            .url(safeUrl)
            .header("User-Agent", DESKTOP_BROWSER_UA)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,video/*,*/*;q=0.8")
            .header("Accept-Language", "en-US,en;q=0.9")
        when {
            method.equals("POST", true) -> {
                rb.post((formBody ?: "").toRequestBody("application/x-www-form-urlencoded; charset=utf-8".toMediaType()))
            }
            method.equals("HEAD", true) -> rb.head()
            else -> rb.get()
        }
        headers.forEach { (k, v) ->
            val name = k.trim()
            val clean = sanitizeHeaderValue(v)
            if (HEADER_NAME_RE.matches(name) && clean.isNotEmpty()) rb.header(name, clean)
        }
        return http.newCall(rb.build()).execute()
    }

    fun seedCookieHeader(url: String?, cookieHeader: String?) {
        if (url.isNullOrBlank() || cookieHeader.isNullOrBlank()) return
        val httpUrl = runCatching { okhttp3.HttpUrl.Builder().apply {
            val u = URI.create(sanitizeUrl(url))
            scheme(u.scheme ?: "https")
            host(u.host ?: return)
            if (u.port > 0) port(u.port)
        }.build() }.getOrNull() ?: return
        val parsed = mutableListOf<Cookie>()
        for (pair in cookieHeader.split(';')) {
            val eq = pair.indexOf('=')
            if (eq > 0) {
                val n = pair.substring(0, eq).trim()
                val v = pair.substring(eq + 1).trim()
                if (n.isNotEmpty()) {
                    Cookie.parse(httpUrl, "$n=$v")?.let { parsed.add(it) }
                }
            }
        }
        if (parsed.isNotEmpty()) {
            sharedCookieJar.saveFromResponse(httpUrl, parsed)
        }
    }

    fun getMergedCookieHeader(vararg urls: String?): String? {
        val merged = LinkedHashMap<String, String>()
        for (raw in urls) {
            if (raw.isNullOrBlank() || !isPublicHttpUrl(raw)) continue
            val clean = sanitizeUrl(raw)
            runCatching {
                val u = URI.create(clean)
                val httpUrl = HttpUrl.Builder()
                    .scheme(u.scheme ?: "https")
                    .host(u.host ?: return@runCatching)
                    .apply { if (u.port > 0) port(u.port) }
                    .encodedPath(u.rawPath?.takeIf { it.isNotEmpty() } ?: "/")
                    .build()
                for (c in sharedCookieJar.loadForRequest(httpUrl)) {
                    merged[c.name] = c.value
                }
            }
            runCatching {
                val wvCookie = android.webkit.CookieManager.getInstance().getCookie(clean)
                if (!wvCookie.isNullOrBlank()) {
                    for (pair in wvCookie.split(';')) {
                        val eq = pair.indexOf('=')
                        if (eq > 0) {
                            val n = pair.substring(0, eq).trim()
                            val v = pair.substring(eq + 1).trim()
                            if (n.isNotEmpty()) merged[n] = v
                        }
                    }
                }
            }
        }
        if (merged.isEmpty()) return null
        val header = merged.entries.joinToString("; ") { "${it.key}=${it.value}" }
        return sanitizeHeaderValue(header).takeIf { it.isNotEmpty() }
    }

    fun deriveOrigin(rawUrl: String?): String? {
        if (rawUrl.isNullOrBlank() || !isPublicHttpUrl(rawUrl)) return null
        return runCatching {
            val u = URI.create(sanitizeUrl(rawUrl))
            val scheme = u.scheme ?: return@runCatching null
            val host = u.host ?: return@runCatching null
            if (u.port > 0 && !((scheme.equals("https", true) && u.port == 443) || (scheme.equals("http", true) && u.port == 80))) {
                "$scheme://$host:${u.port}"
            } else {
                "$scheme://$host"
            }
        }.getOrNull()
    }

    fun sanitizeHeaderValue(raw: String?): String {
        if (raw == null) return ""
        return buildString(raw.length) {
            for (c in raw) {
                if ((c.code in 0x20..0x7e) || c == '\t') append(c)
            }
        }.trim()
    }
}
