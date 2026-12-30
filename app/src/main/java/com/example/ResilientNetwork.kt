package com.example

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.SystemClock
import android.util.Log
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.ConnectionSpec
import okhttp3.CookieJar
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import okhttp3.TlsVersion
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.SocketAddress
import java.net.URI
import java.net.URLEncoder
import java.net.UnknownHostException
import javax.net.SocketFactory
import java.security.SecureRandom
import java.util.Arrays
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

object ResilientNetwork {
    private const val TAG = "NetClient"
    private val zaiSemaphore = Semaphore(1, true)
    private val secureRng = SecureRandom()

    private val STEALTH_USER_AGENTS = listOf(
        "Mozilla/5.0 (Linux; Android 15; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Mobile Safari/537.36",
        "Mozilla/5.0 (Linux; Android 15; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/135.0.0.0 Mobile Safari/537.36",
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Mobile Safari/537.36",
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/135.0.0.0 Safari/537.36",
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36",
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/135.0.0.0 Safari/537.36"
    )

    private val STRICT_MODERN_TLS_SPEC = ConnectionSpec.Builder(ConnectionSpec.MODERN_TLS)
        .tlsVersions(TlsVersion.TLS_1_3, TlsVersion.TLS_1_2)
        .build()

    private val providerPools = ConcurrentHashMap<String, ConnectionPool>()
    private val lastProviderShieldUa = ConcurrentHashMap<String, String>()

    fun pickStealthUserAgent(providerTag: String = "", host: String = ""): String {
        val prov = AiModelPolicy.resolveProviderFromUrlOrTag(host, providerTag)
        val rawMix = secureRng.nextInt(Int.MAX_VALUE) xor prov.hashCode() xor (System.nanoTime().toInt())
        val idx = ((rawMix and Int.MAX_VALUE) % STEALTH_USER_AGENTS.size)
        val ua = STEALTH_USER_AGENTS[idx]
        if (prov.isNotEmpty()) {
            lastProviderShieldUa[prov] = ua
        }
        return ua
    }

    /**
     * Appends 16..160 random ASCII spaces to valid JSON bodies so encrypted TLS frame lengths vary per request
     * without breaking strict RFC-8259 JSON schema validation on Groq/Google/OpenAI-compat servers.
     */
    fun padJsonBodyRandomly(jsonBody: String): String {
        val trimmed = jsonBody.trimEnd()
        if (trimmed.isEmpty()) return jsonBody
        val looksJson = (trimmed.startsWith("{") && trimmed.endsWith("}")) ||
            (trimmed.startsWith("[") && trimmed.endsWith("]"))
        if (!looksJson) return jsonBody
        val padLen = 16 + secureRng.nextInt(145)
        return buildString(trimmed.length + padLen) {
            append(trimmed)
            repeat(padLen) { append(' ') }
        }
    }

    private fun getOrCreateProviderPool(providerKey: String): ConnectionPool {
        val norm = providerKey.trim().lowercase().ifEmpty { "default" }
        return providerPools.computeIfAbsent(norm) {
            ConnectionPool(2, 45, TimeUnit.SECONDS)
        }
    }

    private fun isCellularWithoutVpn(): Boolean {
        val ctx = appContext ?: return false
        return runCatching {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return@runCatching false
            val net = cm.activeNetwork ?: return@runCatching false
            val caps = cm.getNetworkCapabilities(net) ?: return@runCatching false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
                !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        }.getOrDefault(false)
    }

    @Volatile
    internal var testSystemDnsOrVpnOverride: Boolean? = null

    private fun isSystemPrivateDnsOrVpnActive(): Boolean {
        testSystemDnsOrVpnOverride?.let { return it }
        val ctx = appContext ?: return false
        return runCatching {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return@runCatching false
            val net = cm.activeNetwork ?: return@runCatching false
            val caps = cm.getNetworkCapabilities(net)
            if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true) return@runCatching true
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val links = cm.getLinkProperties(net)
                if (links?.isPrivateDnsActive == true) return@runCatching true
            }
            false
        }.getOrDefault(false)
    }

    const val DEFAULT_MAX_RESPONSE_BYTES = 4L * 1024L * 1024L
    const val MAX_TTS_RESPONSE_BYTES = 15L * 1024L * 1024L
    private const val MAX_DOH_RESPONSE_BYTES = 512L * 1024L
    private const val NET_PREFS = "net_route_state"
    private const val LEGACY_NET_PREFS = "TankNetPrefs"
    private const val KEY_ORBOT_SOCKS_ENABLED = "orbot_socks_enabled"

    @Volatile
    private var orbotSocksHost: String = "127.0.0.1"

    @Volatile
    private var orbotSocksPort: Int = 9050

    @Volatile
    private var orbotSocksEnabled: Boolean = false

    fun setOrbotSocksEnabled(context: Context?, enabled: Boolean) {
        val prev = orbotSocksEnabled
        orbotSocksEnabled = enabled
        context?.applicationContext?.let { ctx ->
            runCatching {
                SystemPrefsMigrator.prefs(ctx, NET_PREFS, LEGACY_NET_PREFS)
                    .edit()
                    .putBoolean(KEY_ORBOT_SOCKS_ENABLED, enabled)
                    .apply()
            }
        }
        if (prev != enabled) {
            clearDnsCache()
            resetAllProviderConnectionPools()
            Log.d(TAG, "Orbot SOCKS5 tunnel mode=${if (enabled) "STRICT_ON" else "OFF"}")
        }
    }

    fun isOrbotSocksEnabled(context: Context? = appContext): Boolean {
        if (context != null) {
            runCatching {
                val saved = SystemPrefsMigrator.prefs(context.applicationContext, NET_PREFS, LEGACY_NET_PREFS)
                    .getBoolean(KEY_ORBOT_SOCKS_ENABLED, orbotSocksEnabled)
                orbotSocksEnabled = saved
            }
        }
        return orbotSocksEnabled
    }

    internal fun setOrbotSocksEndpointForTest(host: String = "127.0.0.1", port: Int = 9050) {
        orbotSocksHost = host.trim().ifEmpty { "127.0.0.1" }
        orbotSocksPort = port.coerceIn(1, 65535)
        clearDnsCache()
        resetAllProviderConnectionPools()
    }

    internal fun resetOrbotSocksForTest(context: Context? = null) {
        orbotSocksHost = "127.0.0.1"
        orbotSocksPort = 9050
        setOrbotSocksEnabled(context, false)
    }

    internal fun isLocalOrbotSocksReachable(): Boolean {
        return runCatching {
            Socket().use { s ->
                s.connect(
                    InetSocketAddress(InetAddress.getByAddress(orbotSocksHost, byteArrayOf(127, 0, 0, 1)), orbotSocksPort),
                    120
                )
                true
            }
        }.getOrDefault(false)
    }

    fun isOrbotSocksReachable(): Boolean = isLocalOrbotSocksReachable()

    fun resetAllProviderConnectionPools() {
        runCatching { httpClient.connectionPool.evictAll() }
        runCatching { torHttpClient.connectionPool.evictAll() }
        providerPools.values.forEach { pool -> runCatching { pool.evictAll() } }
    }
    private const val DOH_CACHE_TTL_MS = 10 * 60 * 1000L
    private const val SYSTEM_DNS_TIMEOUT_MS = 2_000L
    private const val DOH_RACE_TIMEOUT_MS = 4_200L
    private const val DOH_OUTAGE_COOLDOWN_MS = 12_000L
    const val DEFAULT_NEXTDNS_HOST = ""

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var lastAllDohFailedAtMs: Long = 0L

    @Volatile
    private var networkCallbackRegistered: Boolean = false

    @Volatile
    private var lastNetworkSignature: String? = null

    @Volatile
    private var configuredNextDnsHost: String = DEFAULT_NEXTDNS_HOST

    @Volatile
    private var configuredNextDnsProfileId: String = ""

    fun parseNextDnsProfileId(raw: String): String {
        val cleaned = raw.trim().lowercase()
        if (cleaned.isEmpty()) return ""
        val withoutProto = cleaned.removePrefix("https://").removePrefix("http://")
        return when {
            withoutProto.startsWith("dns.nextdns.io/") ->
                withoutProto.removePrefix("dns.nextdns.io/").substringBefore('/').substringBefore('?')
            withoutProto.contains(".dns.nextdns.io") ->
                withoutProto.substringBefore(".dns.nextdns.io").substringAfterLast('.')
            withoutProto.matches(Regex("^[a-z0-9]{4,16}$")) -> withoutProto
            else -> ""
        }.filter { it.isLetterOrDigit() || it == '-' || it == '_' }
    }

    fun setNextDnsProfile(hostOrId: String) {
        val trimmed = hostOrId.trim().lowercase()
        val id = parseNextDnsProfileId(trimmed)
        val normalizedHost = when {
            trimmed.isEmpty() -> ""
            id.isNotEmpty() -> "$id.dns.nextdns.io"
            else -> trimmed
        }
        if (normalizedHost != configuredNextDnsHost || id != configuredNextDnsProfileId) {
            configuredNextDnsHost = normalizedHost
            configuredNextDnsProfileId = id
            clearDnsCache()
            resetAllProviderConnectionPools()
            Log.d(TAG, "NextDNS profile updated: host=$configuredNextDnsHost id=$configuredNextDnsProfileId")
        }
    }

    fun getNextDnsHost(): String = configuredNextDnsHost
    fun getNextDnsProfileId(): String = configuredNextDnsProfileId

    fun init(context: Context) {
        val appCtx = context.applicationContext
        appContext = appCtx
        isOrbotSocksEnabled(appCtx)
        registerNetworkChangeWatcher(appCtx)
    }

    private fun registerNetworkChangeWatcher(ctx: Context) {
        if (networkCallbackRegistered) return
        synchronized(this) {
            if (networkCallbackRegistered) return
            try {
                val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
                cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        val caps = runCatching { cm.getNetworkCapabilities(network) }.getOrNull()
                        handleNetworkTopologyChanged(network, caps)
                    }

                    override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                        handleNetworkTopologyChanged(network, networkCapabilities)
                    }

                    override fun onLost(network: Network) {
                        lastNetworkSignature = null
                        clearDnsCache()
                        resetAllProviderConnectionPools()
                    }
                })
                networkCallbackRegistered = true
            } catch (e: Exception) {
                Log.w(TAG, "Failed to register NetworkCallback: ${e.message}")
            }
        }
    }

    private fun handleNetworkTopologyChanged(network: Network, caps: NetworkCapabilities?) {
        val sig = buildString {
            append(network.toString())
            append('|')
            if (caps != null) {
                append(caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))
                append(caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR))
                append(caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN))
            }
        }
        val prev = lastNetworkSignature
        lastNetworkSignature = sig
        if (prev != null && prev != sig) {
            Log.d(TAG, "Network changed ($prev -> $sig); resetting DNS cache & connection pool")
            clearDnsCache()
            resetAllProviderConnectionPools()
        }
    }

    data class HttpResponse(
        val ok: Boolean,
        val status: Int,
        val body: String,
        val error: String = "",
        val resolvedVia: String = "",
        val elapsedMs: Long = 0L,
        val lastModified: String = ""
    )

    private data class CachedDnsEntry(
        val addresses: List<InetAddress>,
        val via: String,
        val expiresAtMs: Long
    )

    private val dnsCache = ConcurrentHashMap<String, CachedDnsEntry>()
    private val lastResolutionSource = ConcurrentHashMap<String, String>()
    private val dnsExecutor = Executors.newCachedThreadPool()

    internal fun syntheticSocks5Address(hostname: String): InetAddress {
        val cleanHost = hostname.trim().lowercase().trimEnd('.')
        val h = cleanHost.hashCode()
        val b2 = ((h ushr 8) and 0xFF).let { if (it == 0) 1 else it }.toByte()
        val b3 = (h and 0xFF).let { if (it == 0 || it == 255) 42 else it }.toByte()
        return InetAddress.getByAddress(cleanHost, byteArrayOf(10, 250.toByte(), b2, b3))
    }

    /**
     * SOCKS5 SocketFactory that ALWAYS passes target domain via ATYP = 0x03 (remote Tor DNS resolution),
     * preventing OkHttp from ever touching local ISP/system DNS before opening the tunnel socket.
     */
    internal class Socks5TorSocketFactory(
        private val proxyHostProvider: () -> String,
        private val proxyPortProvider: () -> Int
    ) : SocketFactory() {

        private inner class Socks5Socket : Socket() {
            override fun connect(endpoint: SocketAddress) {
                connect(endpoint, 15_000)
            }

            override fun connect(endpoint: SocketAddress, timeout: Int) {
                val isa = endpoint as? InetSocketAddress
                    ?: throw IOException("Unsupported SocketAddress for SOCKS5")
                val targetHost = (runCatching { isa.address?.hostName }.getOrNull() ?: isa.hostString)
                    .trim()
                    .trimEnd('.')
                val targetPort = isa.port
                if (targetHost.isEmpty() || targetPort !in 1..65535) {
                    throw IOException("Invalid SOCKS5 target $targetHost:$targetPort")
                }
                val hostBytes = targetHost.toByteArray(Charsets.UTF_8)
                if (hostBytes.isEmpty() || hostBytes.size > 255) {
                    throw IOException("SOCKS5 hostname too long: $targetHost")
                }

                val pHost = proxyHostProvider()
                val pPort = proxyPortProvider()
                val proxyAddr = InetSocketAddress(InetAddress.getByAddress(pHost, byteArrayOf(127, 0, 0, 1)), pPort)
                val connectTimeoutMs = if (timeout > 0) timeout else 15_000
                super.connect(proxyAddr, connectTimeoutMs)
                soTimeout = connectTimeoutMs

                try {
                    val out = getOutputStream()
                    val inp = DataInputStream(getInputStream())

                    // RFC 1928 Greeting: VER=5, NMETHODS=1, NO_AUTH=0
                    out.write(byteArrayOf(0x05, 0x01, 0x00))
                    out.flush()
                    val greet = ByteArray(2)
                    inp.readFully(greet)
                    if (greet[0] != 0x05.toByte() || greet[1] != 0x00.toByte()) {
                        throw IOException("Orbot SOCKS5 auth handshake rejected (${greet[1].toInt() and 0xFF})")
                    }

                    // RFC 1928 CONNECT with ATYP = 0x03 (DOMAINNAME -> Tor exit resolves DNS remotely)
                    val req = ByteArray(4 + 1 + hostBytes.size + 2)
                    req[0] = 0x05
                    req[1] = 0x01 // CONNECT
                    req[2] = 0x00 // RSV
                    req[3] = 0x03 // ATYP_DOMAINNAME
                    req[4] = hostBytes.size.toByte()
                    System.arraycopy(hostBytes, 0, req, 5, hostBytes.size)
                    val portOff = 5 + hostBytes.size
                    req[portOff] = ((targetPort ushr 8) and 0xFF).toByte()
                    req[portOff + 1] = (targetPort and 0xFF).toByte()
                    out.write(req)
                    out.flush()

                    val hdr = ByteArray(4)
                    inp.readFully(hdr)
                    if (hdr[0] != 0x05.toByte()) {
                        throw IOException("Invalid Orbot SOCKS5 reply version")
                    }
                    val rep = hdr[1].toInt() and 0xFF
                    when (hdr[3].toInt() and 0xFF) {
                        0x01 -> inp.readFully(ByteArray(4 + 2))
                        0x04 -> inp.readFully(ByteArray(16 + 2))
                        0x03 -> {
                            val bLen = inp.readUnsignedByte()
                            inp.readFully(ByteArray(bLen + 2))
                        }
                        else -> throw IOException("Unsupported SOCKS5 reply ATYP")
                    }
                    if (rep != 0x00) {
                        throw IOException("Orbot SOCKS5 CONNECT error code=$rep host=$targetHost")
                    }
                    soTimeout = 0
                } catch (t: Throwable) {
                    runCatching { close() }
                    if (t is IOException) throw t
                    throw IOException("Orbot SOCKS5 tunnel error: ${t.message}", t)
                }
            }
        }

        override fun createSocket(): Socket = Socks5Socket()

        override fun createSocket(host: String, port: Int): Socket =
            Socks5Socket().apply { connect(InetSocketAddress(syntheticSocks5Address(host), port), 15_000) }

        override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
            Socks5Socket().apply {
                bind(InetSocketAddress(localHost, localPort))
                connect(InetSocketAddress(syntheticSocks5Address(host), port), 15_000)
            }

        override fun createSocket(host: InetAddress, port: Int): Socket =
            Socks5Socket().apply { connect(InetSocketAddress(host, port), 15_000) }

        override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket =
            Socks5Socket().apply {
                bind(InetSocketAddress(localAddress, localPort))
                connect(InetSocketAddress(address, port), 15_000)
            }
    }

    internal val torSocketFactory: SocketFactory = Socks5TorSocketFactory(
        proxyHostProvider = { orbotSocksHost },
        proxyPortProvider = { orbotSocksPort }
    )

    internal val socks5RemoteDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val clean = hostname.trim().lowercase().trimEnd('.')
            val noBrackets = clean.removePrefix("[").removeSuffix("]")
            if (noBrackets.isEmpty() ||
                noBrackets == "localhost" ||
                noBrackets.endsWith(".localhost") ||
                noBrackets.endsWith(".local") ||
                noBrackets.endsWith(".internal") ||
                noBrackets.endsWith(".lan")
            ) {
                throw UnknownHostException("Локальный хост запрещён через Orbot SOCKS5: $clean")
            }
            val literalCheck = runCatching {
                val looksIp = noBrackets.all { it.isDigit() || it == '.' } || noBrackets.contains(':')
                if (looksIp) isPrivateOrRestrictedAddress(InetAddress.getByName(noBrackets)) else false
            }.getOrDefault(false)
            if (literalCheck) {
                throw UnknownHostException("Приватный IP запрещён через Orbot SOCKS5: $clean")
            }
            if (!isLocalOrbotSocksReachable()) {
                lastResolutionSource[clean] = "orbot-offline-blocked"
                throw UnknownHostException("Включён строгий Orbot SOCKS5 ($orbotSocksHost:$orbotSocksPort), но Orbot не запущен — открой Orbot или выключи тумблер")
            }
            lastResolutionSource[clean] = "orbot-socks5"
            return listOf(syntheticSocks5Address(clean))
        }
    }

    // Bootstrap DNS for dns.nextdns.io so NextDNS works even if ISP/HyperOS System DNS is completely down
    private val nextDnsBootstrapDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val clean = hostname.trim().lowercase()
            if (clean == "dns.nextdns.io" || clean.endsWith(".dns.nextdns.io")) {
                try {
                    val sys = Dns.SYSTEM.lookup(clean).filterNot { isPrivateOrRestrictedAddress(it) }
                    if (sys.isNotEmpty()) return sys
                } catch (_: Exception) {
                }
                return listOf(
                    InetAddress.getByName("45.90.28.0"),
                    InetAddress.getByName("45.90.30.0")
                )
            }
            return Dns.SYSTEM.lookup(hostname)
        }
    }

    private val dohBootstrapClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(nextDnsBootstrapDns)
            .cookieJar(CookieJar.NO_COOKIES)
            .connectionSpecs(listOf(STRICT_MODERN_TLS_SPEC))
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .writeTimeout(4, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    private val dohTorClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(socks5RemoteDns)
            .socketFactory(torSocketFactory)
            .proxy(Proxy.NO_PROXY)
            .cookieJar(CookieJar.NO_COOKIES)
            .connectionSpecs(listOf(STRICT_MODERN_TLS_SPEC))
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(7, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .writeTimeout(6, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    private fun getActiveDohClient(): OkHttpClient =
        if (orbotSocksEnabled) dohTorClient else dohBootstrapClient

    fun clearDnsCache() {
        dnsCache.clear()
        lastResolutionSource.clear()
        lastAllDohFailedAtMs = 0L
    }

    private val dohEndpoints = listOf(
        "1.1.1.1" to "https://1.1.1.1/dns-query",
        "8.8.8.8" to "https://8.8.8.8/resolve",
        "1.0.0.1" to "https://1.0.0.1/dns-query",
        "8.8.4.4" to "https://8.8.4.4/resolve"
    )

    private fun isSinkholeOrInvalid(addr: InetAddress): Boolean {
        if (addr.isAnyLocalAddress || addr.isLoopbackAddress || addr.isLinkLocalAddress || addr.isMulticastAddress) {
            return true
        }
        val host = addr.hostAddress ?: return true
        return host == "0.0.0.0" || host == "::" || host == "127.0.0.1" || host == "::1"
    }

    private fun checkNetworkPrecondition(): String? {
        val ctx = appContext ?: return null
        return try {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return null
            var net = cm.activeNetwork
            if (net == null) {
                // HyperOS App Freezer can briefly report null activeNetwork right after resume
                runCatching { Thread.sleep(250L) }
                net = cm.activeNetwork
            }
            if (net == null) {
                return "Нет активной сети на устройстве (Wi-Fi/моб. сеть выключены или блокировка без VPN)"
            }
            val caps = cm.getNetworkCapabilities(net)
                ?: return "Сеть не передаёт параметры устройству"
            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                return "Активная сеть без выхода в интернет"
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    internal fun readResponseBodyBytesBounded(body: ResponseBody?, maxBytes: Long): ByteArray {
        if (body == null) return ByteArray(0)
        val declared = body.contentLength()
        if (declared > maxBytes) {
            throw IOException("Ответ сервера превысил лимит (${declared} > $maxBytes байт)")
        }
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0L
        body.byteStream().use { input ->
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                total += read
                if (total > maxBytes) {
                    throw IOException("Ответ сервера превысил безопасный лимит (${maxBytes / 1024L} КБ)")
                }
                out.write(buf, 0, read)
            }
        }
        return out.toByteArray()
    }

    internal fun readResponseBodyTextBounded(body: ResponseBody?, maxBytes: Long): String {
        if (body == null) return ""
        val bytes = readResponseBodyBytesBounded(body, maxBytes)
        if (bytes.isEmpty()) return ""
        val charset = runCatching { body.contentType()?.charset(Charsets.UTF_8) }.getOrNull() ?: Charsets.UTF_8
        return String(bytes, charset)
    }

    fun isLoopbackEndpointReachable(urlString: String, timeoutMs: Int = 250): Boolean {
        val clean = urlString.trim()
        if (clean.isEmpty()) return false
        return try {
            val uri = URI(clean)
            val host = (uri.host ?: "").trim().lowercase().trim('[', ']')
            if (host != "127.0.0.1" && host != "localhost" && host != "::1") return false
            val port = when {
                uri.port > 0 -> uri.port
                uri.scheme.equals("https", ignoreCase = true) -> 443
                else -> 80
            }
            val bindHost = if (host == "::1") "::1" else "127.0.0.1"
            Socket().use { sock ->
                sock.connect(InetSocketAddress(bindHost, port), timeoutMs.coerceIn(80, 1_500))
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    fun resolveSystemDnsOnly(hostname: String): List<InetAddress> {
        val future = dnsExecutor.submit(Callable {
            val all = Dns.SYSTEM.lookup(hostname)
            val publicOnly = all.filterNot { isPrivateOrRestrictedAddress(it) || isSinkholeOrInvalid(it) }
            if (publicOnly.isEmpty()) {
                throw UnknownHostException("Private/restricted DNS answer rejected for $hostname")
            }
            publicOnly
        })
        return try {
            val res = future.get(SYSTEM_DNS_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            if (res.isEmpty()) throw UnknownHostException("Sinkholed or empty DNS for $hostname")
            res
        } catch (e: Exception) {
            future.cancel(true)
            throw UnknownHostException("${e.cause?.message ?: e.message ?: "System DNS failed"} ($hostname)")
        }
    }

    // Minimal RFC 1035 wire-format DNS query builder for RFC 8484 DoH (used by NextDNS)
    private fun buildDnsWireQuery(hostname: String, qTypeInt: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream(64)
        // Header: ID=0x0000 (recommended by RFC 8484), Flags=0x0100 (RD=1), QDCOUNT=1, AN=0, NS=0, AR=0
        out.write(0); out.write(0)
        out.write(0x01); out.write(0x00)
        out.write(0); out.write(1)
        out.write(0); out.write(0)
        out.write(0); out.write(0)
        out.write(0); out.write(0)

        for (label in hostname.trim().trimEnd('.').split('.')) {
            val lb = label.toByteArray(Charsets.UTF_8)
            if (lb.isEmpty() || lb.size > 63) continue
            out.write(lb.size)
            out.write(lb)
        }
        out.write(0) // Root terminator
        out.write((qTypeInt ushr 8) and 0xFF); out.write(qTypeInt and 0xFF)
        out.write(0); out.write(1) // QCLASS = IN
        return out.toByteArray()
    }

    private fun skipDnsName(pkt: ByteArray, startOffset: Int): Int {
        var pos = startOffset
        var safety = 0
        while (pos < pkt.size && safety++ < 128) {
            val len = pkt[pos].toInt() and 0xFF
            if (len == 0) return pos + 1
            if ((len and 0xC0) == 0xC0) return pos + 2
            pos += 1 + len
        }
        return pkt.size
    }

    private fun parseDnsWireResponse(pkt: ByteArray): List<InetAddress> {
        if (pkt.size < 12) return emptyList()
        val rcode = pkt[3].toInt() and 0x0F
        if (rcode != 0) return emptyList()
        val qdCount = ((pkt[4].toInt() and 0xFF) shl 8) or (pkt[5].toInt() and 0xFF)
        val anCount = ((pkt[6].toInt() and 0xFF) shl 8) or (pkt[7].toInt() and 0xFF)

        var pos = 12
        for (i in 0 until qdCount) {
            pos = skipDnsName(pkt, pos)
            pos += 4 // QTYPE + QCLASS
            if (pos > pkt.size) return emptyList()
        }

        val addrs = mutableListOf<InetAddress>()
        for (i in 0 until anCount) {
            if (pos >= pkt.size) break
            pos = skipDnsName(pkt, pos)
            if (pos + 10 > pkt.size) break
            val type = ((pkt[pos].toInt() and 0xFF) shl 8) or (pkt[pos + 1].toInt() and 0xFF)
            val rdLength = ((pkt[pos + 8].toInt() and 0xFF) shl 8) or (pkt[pos + 9].toInt() and 0xFF)
            pos += 10
            if (pos + rdLength > pkt.size) break
            if ((type == 1 && rdLength == 4) || (type == 28 && rdLength == 16)) {
                val rawIp = pkt.copyOfRange(pos, pos + rdLength)
                try {
                    val addr = InetAddress.getByAddress(rawIp)
                    if (!isPrivateOrRestrictedAddress(addr)) addrs.add(addr)
                } catch (_: Exception) {
                }
            }
            pos += rdLength
        }
        return addrs
    }

    private fun queryNextDnsWireSingle(
        hostname: String,
        qType: String,
        profileId: String,
        activeCalls: CopyOnWriteArrayList<Call>
    ): Pair<List<InetAddress>, String> {
        val qTypeInt = if (qType == "AAAA") 28 else 1
        val wireBody = buildDnsWireQuery(hostname, qTypeInt)
        val mediaType = "application/dns-message".toMediaType()
        val url = "https://dns.nextdns.io/$profileId"
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/dns-message")
            .header("User-Agent", pickStealthUserAgent("nextdns", "dns.nextdns.io"))
            .header("Cache-Control", "no-store")
            .post(wireBody.toRequestBody(mediaType))
            .build()
        val call = getActiveDohClient().newCall(req)
        activeCalls.add(call)
        try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw UnknownHostException("nextdns:$profileId($qType)=HTTP ${resp.code}")
                }
                val bytes = readResponseBodyBytesBounded(resp.body, MAX_DOH_RESPONSE_BYTES)
                if (bytes.isEmpty()) throw UnknownHostException("nextdns:$profileId=empty body")
                val ips = parseDnsWireResponse(bytes)
                if (ips.isEmpty()) {
                    throw UnknownHostException("nextdns:$profileId($qType)=empty")
                }
                return ips to (if (orbotSocksEnabled) "orbot->nextdns:$profileId" else "nextdns:$profileId")
            }
        } catch (t: Throwable) {
            if (t is UnknownHostException) throw t
            throw UnknownHostException("nextdns:$profileId($qType)=${t.javaClass.simpleName}")
        }
    }

    private fun queryDohSingle(
        hostname: String,
        qType: String,
        label: String,
        baseUrl: String,
        activeCalls: CopyOnWriteArrayList<Call>
    ): Pair<List<InetAddress>, String> {
        val encoded = URLEncoder.encode(hostname, "UTF-8")
        val url = "$baseUrl?name=$encoded&type=$qType"
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/dns-json")
            .header("User-Agent", pickStealthUserAgent("doh", label))
            .header("Cache-Control", "no-store")
            .get()
            .build()
        val call = getActiveDohClient().newCall(req)
        activeCalls.add(call)
        try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw UnknownHostException("$label($qType)=HTTP ${resp.code}")
                }
                val body = readResponseBodyTextBounded(resp.body, MAX_DOH_RESPONSE_BYTES)
                val json = JSONObject(body)
                val status = json.optInt("Status", -1)
                val answers = json.optJSONArray("Answer")
                val ips = mutableListOf<InetAddress>()
                if (status == 0 && answers != null) {
                    for (i in 0 until answers.length()) {
                        val ans = answers.optJSONObject(i) ?: continue
                        val type = ans.optInt("type", -1)
                        if (type == 1 || type == 28) {
                            val data = ans.optString("data", "").trim()
                            if (data.isNotEmpty()) {
                                try {
                                    val addr = InetAddress.getByName(data)
                                    if (!isPrivateOrRestrictedAddress(addr)) ips.add(addr)
                                } catch (_: Exception) {
                                }
                            }
                        }
                    }
                }
                if (ips.isEmpty()) {
                    throw UnknownHostException("$label($qType)=empty(dnsStatus=$status)")
                }
                return ips to (if (orbotSocksEnabled) "Orbot->DoH $label" else "DoH $label")
            }
        } catch (t: Throwable) {
            if (t is UnknownHostException) throw t
            throw UnknownHostException("$label($qType)=${t.javaClass.simpleName}")
        }
    }

    fun resolveViaNextDnsOnly(hostname: String): Pair<List<InetAddress>, String> {
        val profileId = configuredNextDnsProfileId
        if (profileId.isEmpty()) {
            throw UnknownHostException("NextDNS профиль не указан")
        }
        val activeCalls = CopyOnWriteArrayList<Call>()
        val ecs = ExecutorCompletionService<Pair<List<InetAddress>, String>>(dnsExecutor)
        val futures = listOf("A", "AAAA").map { qType ->
            ecs.submit(Callable { queryNextDnsWireSingle(hostname, qType, profileId, activeCalls) })
        }
        val ipv4 = mutableListOf<InetAddress>()
        val ipv6 = mutableListOf<InetAddress>()
        val errs = mutableListOf<String>()
        val deadlineNs = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(3_200L)
        try {
            var done = 0
            while (done < futures.size) {
                val remMs = TimeUnit.NANOSECONDS.toMillis(deadlineNs - System.nanoTime())
                val waitMs = if (ipv4.isNotEmpty() || ipv6.isNotEmpty()) minOf(remMs, 250L) else remMs
                if (waitMs <= 0L) break
                val f = ecs.poll(waitMs, TimeUnit.MILLISECONDS) ?: break
                done++
                try {
                    val (addrs, _) = f.get()
                    addrs.forEach { a ->
                        if (a is java.net.Inet6Address) ipv6.add(a) else ipv4.add(a)
                    }
                    if (ipv4.isNotEmpty() && ipv6.isNotEmpty()) break
                } catch (ee: ExecutionException) {
                    errs.add(ee.cause?.message ?: ee.message ?: "error")
                }
            }
        } finally {
            activeCalls.forEach { runCatching { it.cancel() } }
            futures.forEach { it.cancel(true) }
        }
        val combined = interleaveAddrs(ipv4, ipv6)
        if (combined.isEmpty()) {
            throw UnknownHostException(errs.firstOrNull() ?: "NextDNS $profileId timeout")
        }
        return combined to "nextdns:$profileId"
    }

    private fun interleaveAddrs(ipv4: List<InetAddress>, ipv6: List<InetAddress>): List<InetAddress> {
        val out = mutableListOf<InetAddress>()
        val maxLen = maxOf(ipv4.size, ipv6.size)
        for (idx in 0 until maxLen) {
            if (idx < ipv4.size && !out.contains(ipv4[idx])) out.add(ipv4[idx])
            if (idx < ipv6.size && !out.contains(ipv6[idx])) out.add(ipv6[idx])
        }
        return out
    }

    fun resolveViaDohOnly(hostname: String, bypassCooldown: Boolean = false): Pair<List<InetAddress>, String> {
        if (!bypassCooldown && lastAllDohFailedAtMs > 0L) {
            val sinceFail = SystemClock.elapsedRealtime() - lastAllDohFailedAtMs
            if (sinceFail in 0 until DOH_OUTAGE_COOLDOWN_MS) {
                throw UnknownHostException("Внешние DoH-серверы (NextDNS / 1.1.1.1 / 8.8.8.8) не отвечают — блокировка трафика приложению или нет интернета")
            }
        }

        val profileId = configuredNextDnsProfileId
        val allErrors = mutableListOf<String>()
        val nextDnsIpv4 = mutableListOf<InetAddress>()
        val nextDnsIpv6 = mutableListOf<InetAddress>()
        val fallbackIpv4 = mutableListOf<InetAddress>()
        val fallbackIpv6 = mutableListOf<InetAddress>()
        var fallbackSource = ""

        val ecs = ExecutorCompletionService<Pair<List<InetAddress>, String>>(dnsExecutor)
        val activeCalls = CopyOnWriteArrayList<Call>()
        val futures = mutableListOf<java.util.concurrent.Future<Pair<List<InetAddress>, String>>>()

        if (profileId.isNotEmpty()) {
            listOf("A", "AAAA").forEach { qType ->
                futures.add(ecs.submit(Callable {
                    val (addrs, src) = queryNextDnsWireSingle(hostname, qType, profileId, activeCalls)
                    addrs to "$src($qType)"
                }))
            }
        }

        dohEndpoints.forEach { (label, baseUrl) ->
            listOf("A", "AAAA").forEach { qType ->
                futures.add(ecs.submit(Callable {
                    val (addrs, src) = queryDohSingle(hostname, qType, label, baseUrl, activeCalls)
                    addrs to "$src($qType)"
                }))
            }
        }

        val deadlineNs = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(DOH_RACE_TIMEOUT_MS)

        try {
            var completedCount = 0
            while (completedCount < futures.size) {
                val hasNextDns = nextDnsIpv4.isNotEmpty() || nextDnsIpv6.isNotEmpty()
                val hasFallback = fallbackIpv4.isNotEmpty() || fallbackIpv6.isNotEmpty()
                val remainingMs = TimeUnit.NANOSECONDS.toMillis(deadlineNs - System.nanoTime())
                // Give NextDNS a short priority window if public DoH replied first
                val waitMs = when {
                    hasNextDns -> minOf(remainingMs, 250L)
                    hasFallback -> minOf(remainingMs, if (profileId.isNotEmpty()) 450L else 300L)
                    else -> remainingMs
                }
                if (waitMs <= 0L) break

                val completed = ecs.poll(waitMs, TimeUnit.MILLISECONDS) ?: break
                completedCount++
                try {
                    val (addrs, srcTag) = completed.get()
                    if (addrs.isNotEmpty()) {
                        val isNext = srcTag.startsWith("nextdns:")
                        if (!isNext && fallbackSource.isEmpty()) fallbackSource = srcTag.substringBefore('(')
                        addrs.forEach { addr ->
                            if (isNext) {
                                if (addr is java.net.Inet6Address) nextDnsIpv6.add(addr) else nextDnsIpv4.add(addr)
                            } else {
                                if (addr is java.net.Inet6Address) fallbackIpv6.add(addr) else fallbackIpv4.add(addr)
                            }
                        }
                        if (nextDnsIpv4.isNotEmpty() && nextDnsIpv6.isNotEmpty()) break
                    }
                } catch (ee: ExecutionException) {
                    allErrors.add(ee.cause?.message ?: ee.message ?: "error")
                }
            }
        } finally {
            activeCalls.forEach { runCatching { it.cancel() } }
            futures.forEach { it.cancel(true) }
        }

        if (nextDnsIpv4.isNotEmpty() || nextDnsIpv6.isNotEmpty()) {
            lastAllDohFailedAtMs = 0L
            return interleaveAddrs(nextDnsIpv4, nextDnsIpv6) to "nextdns:$profileId"
        }

        if (fallbackIpv4.isNotEmpty() || fallbackIpv6.isNotEmpty()) {
            lastAllDohFailedAtMs = 0L
            return interleaveAddrs(fallbackIpv4, fallbackIpv6) to fallbackSource.ifEmpty { "doh" }
        }

        lastAllDohFailedAtMs = SystemClock.elapsedRealtime()
        Log.e(TAG, "DoH race failed for $hostname: ${allErrors.joinToString(", ")}")
        throw UnknownHostException("Нет ответа от NextDNS / 1.1.1.1 / 8.8.8.8 (проверь Wi-Fi, VPN или доступ приложения в сеть в настройках HyperOS)")
    }

    val resilientDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val cleanHost = hostname.trim().lowercase().trimEnd('.')
            if (orbotSocksEnabled) {
                return socks5RemoteDns.lookup(cleanHost)
            }
            val now = SystemClock.elapsedRealtime()
            val cached = dnsCache[cleanHost]
            if (cached != null && now < cached.expiresAtMs && cached.addresses.isNotEmpty() &&
                cached.addresses.none { isPrivateOrRestrictedAddress(it) }
            ) {
                lastResolutionSource[cleanHost] = "${cached.via}(cached)"
                return cached.addresses
            }

            checkNetworkPrecondition()?.let { reason ->
                lastResolutionSource[cleanHost] = "no-network"
                throw UnknownHostException(reason)
            }

            // Reject literal local/private hostnames before any DNS lookup
            val looksIp = cleanHost.all { it.isDigit() || it == '.' } || cleanHost.contains(':')
            if (cleanHost == "localhost" || cleanHost.endsWith(".localhost") || cleanHost.endsWith(".local")) {
                throw UnknownHostException("Локальный хост запрещён ($cleanHost)")
            }
            if (looksIp) {
                val parsed = InetAddress.getByName(cleanHost.removePrefix("[").removeSuffix("]"))
                if (isPrivateOrRestrictedAddress(parsed)) {
                    throw UnknownHostException("Приватный/локальный IP запрещён ($cleanHost)")
                }
                lastResolutionSource[cleanHost] = "literal-public-ip"
                return listOf(parsed)
            }

            // Respect OS-level Private DNS (e.g. NextDNS 8a5865.dns.nextdns.io) and active VPN/ShizuWall:
            // NEVER bypass active system Private DNS or VPN with third-party 1.1.1.1 / 8.8.8.8 DoH.
            if (isSystemPrivateDnsOrVpnActive()) {
                try {
                    val sysAddrs = resolveSystemDnsOnly(cleanHost).filterNot { isPrivateOrRestrictedAddress(it) }
                    if (sysAddrs.isNotEmpty()) {
                        dnsCache[cleanHost] = CachedDnsEntry(sysAddrs, "system-private-dns-or-vpn", now + DOH_CACHE_TTL_MS)
                        lastResolutionSource[cleanHost] = "system-private-dns-or-vpn"
                        return sysAddrs
                    }
                } catch (sysErr: UnknownHostException) {
                    if (configuredNextDnsProfileId.isNotEmpty()) {
                        runCatching {
                            val (ndAddrs, ndSource) = resolveViaNextDnsOnly(cleanHost)
                            val safeNd = ndAddrs.filterNot { isPrivateOrRestrictedAddress(it) }
                            if (safeNd.isNotEmpty()) {
                                dnsCache[cleanHost] = CachedDnsEntry(safeNd, ndSource, now + DOH_CACHE_TTL_MS)
                                lastResolutionSource[cleanHost] = ndSource
                                return safeNd
                            }
                        }
                    }
                    runCatching {
                        val (dohAddrs, dohSource) = resolveViaDohOnly(cleanHost)
                        val safeDoh = dohAddrs.filterNot { isPrivateOrRestrictedAddress(it) }
                        if (safeDoh.isNotEmpty()) {
                            dnsCache[cleanHost] = CachedDnsEntry(safeDoh, dohSource, now + DOH_CACHE_TTL_MS)
                            lastResolutionSource[cleanHost] = dohSource
                            return safeDoh
                        }
                    }
                    lastResolutionSource[cleanHost] = "system-private-dns-failed"
                    throw sysErr
                }
                throw UnknownHostException("Системный Private DNS/VPN не вернул адрес ($cleanHost)")
            }

            // When no OS Private DNS / VPN is active, prefer encrypted DoH on Kyivstar/cellular
            // or when a personal NextDNS profile ID is configured in the app.
            val preferEncryptedDnsFirst = configuredNextDnsProfileId.isNotEmpty() || isCellularWithoutVpn()
            if (preferEncryptedDnsFirst) {
                runCatching {
                    val (dohAddrs, source) = resolveViaDohOnly(cleanHost)
                    val safeAddrs = dohAddrs.filterNot { isPrivateOrRestrictedAddress(it) }
                    if (safeAddrs.isNotEmpty()) {
                        dnsCache[cleanHost] = CachedDnsEntry(safeAddrs, source, now + DOH_CACHE_TTL_MS)
                        lastResolutionSource[cleanHost] = source
                        return safeAddrs
                    }
                }
            }

            try {
                val sysAddrs = resolveSystemDnsOnly(cleanHost).filterNot { isPrivateOrRestrictedAddress(it) }
                if (sysAddrs.isNotEmpty()) {
                    dnsCache[cleanHost] = CachedDnsEntry(sysAddrs, "system", now + DOH_CACHE_TTL_MS)
                    lastResolutionSource[cleanHost] = "system"
                    return sysAddrs
                }
            } catch (sysErr: UnknownHostException) {
                Log.w(TAG, "System DNS failed for $cleanHost (${sysErr.message}), falling back to parallel DoH...")
            }

            val (dohAddrs, source) = resolveViaDohOnly(cleanHost)
            val safeDohAddrs = dohAddrs.filterNot { isPrivateOrRestrictedAddress(it) }
            if (safeDohAddrs.isEmpty() || safeDohAddrs.size != dohAddrs.size) {
                throw UnknownHostException("SSRF-блокировка приватного IP в DNS-ответе ($cleanHost)")
            }
            dnsCache[cleanHost] = CachedDnsEntry(safeDohAddrs, source, now + DOH_CACHE_TTL_MS)
            lastResolutionSource[cleanHost] = source
            Log.d(TAG, "Resolved $cleanHost via $source -> ${safeDohAddrs.firstOrNull()?.hostAddress}")
            return safeDohAddrs
        }
    }

    private fun invalidateDns(urlString: String) {
        try {
            val host = java.net.URL(urlString).host.trim().lowercase()
            if (host.isNotEmpty()) dnsCache.remove(host)
        } catch (_: Exception) {
        }
    }

    val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(resilientDns)
            .cookieJar(CookieJar.NO_COOKIES)
            .connectionSpecs(listOf(STRICT_MODERN_TLS_SPEC, ConnectionSpec.CLEARTEXT))
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    val torHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(socks5RemoteDns)
            .socketFactory(torSocketFactory)
            .proxy(Proxy.NO_PROXY)
            .cookieJar(CookieJar.NO_COOKIES)
            .connectionSpecs(listOf(STRICT_MODERN_TLS_SPEC))
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(22, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .pingInterval(25, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    private fun buildClientForProvider(
        providerKey: String,
        host: String,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
        callTimeoutMs: Int = 0
    ): OkHttpClient {
        val isLocalLoop = host == "127.0.0.1"
        val resolvedProv = AiModelPolicy.resolveProviderFromUrlOrTag(host, providerKey)
        val specList = if (isLocalLoop) {
            listOf(ConnectionSpec.CLEARTEXT, STRICT_MODERN_TLS_SPEC)
        } else {
            listOf(STRICT_MODERN_TLS_SPEC)
        }
        val useTor = !isLocalLoop && orbotSocksEnabled
        val base = if (useTor) torHttpClient else httpClient
        val effectiveConnect = if (useTor) maxOf(connectTimeoutMs, 6_500) else connectTimeoutMs
        return base.newBuilder()
            .cookieJar(CookieJar.NO_COOKIES)
            .connectionPool(getOrCreateProviderPool(if (useTor) "${resolvedProv}_tor" else resolvedProv))
            .connectionSpecs(specList)
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(effectiveConnect.toLong(), TimeUnit.MILLISECONDS)
            .readTimeout(readTimeoutMs.toLong(), TimeUnit.MILLISECONDS)
            .apply {
                if (callTimeoutMs > 0) {
                    val effectiveCall = if (useTor) maxOf(callTimeoutMs, effectiveConnect + 3_000) else callTimeoutMs
                    callTimeout(effectiveCall.toLong(), TimeUnit.MILLISECONDS)
                }
            }
            .build()
    }

    private fun resolveAndVerifyPublicHostBeforeRequest(host: String): HttpResponse? {
        if (orbotSocksEnabled) {
            val check = runCatching { socks5RemoteDns.lookup(host) }
            if (check.isFailure) {
                return HttpResponse(
                    ok = false,
                    status = 0,
                    body = "",
                    error = check.exceptionOrNull()?.message ?: "Orbot SOCKS5 недоступен",
                    resolvedVia = lastResolutionSource[host] ?: "orbot-offline-blocked"
                )
            }
            return null
        }
        val resolved = runCatching { resilientDns.lookup(host) }.getOrElse { err ->
            return HttpResponse(
                ok = false,
                status = 0,
                body = "",
                error = err.message ?: "Ошибка DNS для $host",
                resolvedVia = "dns-failed"
            )
        }
        if (resolved.isEmpty() || resolved.any { isPrivateOrRestrictedAddress(it) }) {
            return HttpResponse(
                ok = false,
                status = 403,
                body = "",
                error = "Заблокирован доступ к приватному/локальному IP ($host)",
                resolvedVia = "ssrf-blocked"
            )
        }
        return null
    }

    fun get(
        urlString: String,
        headers: Map<String, String> = emptyMap(),
        connectTimeoutMs: Int = 15_000,
        readTimeoutMs: Int = 25_000,
        allowLoopback: Boolean = false,
        maxResponseBytes: Long = DEFAULT_MAX_RESPONSE_BYTES
    ): HttpResponse {
        val started = SystemClock.elapsedRealtime()
        val urlErr = checkCustomAiEndpoint(urlString, allowLoopback = allowLoopback)
        if (urlErr != null) {
            return HttpResponse(ok = false, status = 400, body = "", error = urlErr, resolvedVia = "url-blocked")
        }
        val host = runCatching { java.net.URL(urlString).host.lowercase() }.getOrDefault("")
        val isLocalLoop = allowLoopback && host == "127.0.0.1"
        if (!isLocalLoop && host.isNotEmpty()) {
            val authKey = extractAuthKeyFromHeaders(headers)
            if (authKey.isNotEmpty()) {
                AiModelPolicy.validateKeyHostPinning(host, authKey, "")?.let { pinErr ->
                    return HttpResponse(ok = false, status = 403, body = "", error = pinErr, resolvedVia = "host-pinning-blocked")
                }
            }
            resolveAndVerifyPublicHostBeforeRequest(host)?.let { blocked -> return blocked }
        }
        val client = buildClientForProvider("get_$host", host, connectTimeoutMs, readTimeoutMs)

        val builder = Request.Builder()
            .url(urlString)
            .header("Accept", "application/json")
            .header("User-Agent", pickStealthUserAgent("get", host))
            .header("Cache-Control", "no-store")
            .header("Pragma", "no-cache")
            .get()
        applyHeadersAndWipe(builder, headers)

        return executeCall(client, builder.build(), host, urlString, started, maxResponseBytes)
    }

    private fun extractAuthKeyFromHeaders(headers: Map<String, String>): String {
        for ((k, v) in headers) {
            if (k.equals("x-goog-api-key", ignoreCase = true)) return v.trim()
            if (k.equals("Authorization", ignoreCase = true)) {
                return v.trim().removePrefix("Bearer ").removePrefix("bearer ").trim()
            }
        }
        return ""
    }

    private fun applyHeadersAndWipe(builder: Request.Builder, headers: Map<String, String>) {
        headers.forEach { (k, v) ->
            val buf = v.toByteArray(Charsets.UTF_8)
            try {
                builder.header(k, String(buf, Charsets.UTF_8))
            } finally {
                Arrays.fill(buf, 0.toByte())
            }
        }
    }

    fun postJson(
        urlString: String,
        jsonBody: String,
        headers: Map<String, String> = emptyMap(),
        connectTimeoutMs: Int = 20_000,
        readTimeoutMs: Int = 60_000,
        callTimeoutMs: Int = 0,
        expectedProvider: String = "",
        allowLoopback: Boolean = false,
        maxResponseBytes: Long = DEFAULT_MAX_RESPONSE_BYTES
    ): HttpResponse {
        val started = SystemClock.elapsedRealtime()
        val urlErr = checkCustomAiEndpoint(urlString, allowLoopback = allowLoopback)
        if (urlErr != null) {
            return HttpResponse(ok = false, status = 400, body = "", error = urlErr, resolvedVia = "url-blocked")
        }
        val host = runCatching { java.net.URL(urlString).host.lowercase() }.getOrDefault("")
        val isLocalLoop = allowLoopback && host == "127.0.0.1"
        if (!isLocalLoop && host.isNotEmpty()) {
            val authKey = extractAuthKeyFromHeaders(headers)
            val pinErr = AiModelPolicy.validateKeyHostPinning(host, authKey, expectedProvider)
            if (pinErr != null) {
                return HttpResponse(
                    ok = false,
                    status = 403,
                    body = "",
                    error = pinErr,
                    resolvedVia = "host-pinning-blocked"
                )
            }
            resolveAndVerifyPublicHostBeforeRequest(host)?.let { blocked -> return blocked }
        }
        val provKey = AiModelPolicy.resolveProviderFromUrlOrTag(host, expectedProvider)
        val client = buildClientForProvider(provKey, host, connectTimeoutMs, readTimeoutMs, callTimeoutMs)
        val paddedBody = if (!isLocalLoop) padJsonBodyRandomly(jsonBody) else jsonBody

        val mediaType = "application/json; charset=UTF-8".toMediaType()
        val builder = Request.Builder()
            .url(urlString)
            .header("Accept", "application/json")
            .header("User-Agent", pickStealthUserAgent(provKey, host))
            .header("Cache-Control", "no-store")
            .header("Pragma", "no-cache")
            .post(paddedBody.toRequestBody(mediaType))
        applyHeadersAndWipe(builder, headers)

        return executeCall(client, builder.build(), host, urlString, started, maxResponseBytes)
    }

    private fun executeCall(
        client: OkHttpClient,
        request: Request,
        host: String,
        urlString: String,
        startedAtMs: Long,
        maxResponseBytes: Long = DEFAULT_MAX_RESPONSE_BYTES
    ): HttpResponse {
        return try {
            client.newCall(request).execute().use { resp ->
                val body = readResponseBodyTextBounded(resp.body, maxResponseBytes)
                val elapsed = SystemClock.elapsedRealtime() - startedAtMs
                val via = lastResolutionSource[host] ?: if (orbotSocksEnabled && host != "127.0.0.1") "orbot-socks5" else "system"
                val lastMod = resp.header("Last-Modified").orEmpty()
                HttpResponse(
                    ok = resp.isSuccessful,
                    status = resp.code,
                    body = body,
                    resolvedVia = via,
                    elapsedMs = elapsed,
                    lastModified = lastMod
                )
            }
        } catch (t: Throwable) {
            invalidateDns(urlString)
            val elapsed = SystemClock.elapsedRealtime() - startedAtMs
            val msg = t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName
            Log.e(TAG, "HTTP failed host=$host (${t.javaClass.simpleName}: $msg)")
            HttpResponse(
                ok = false,
                status = 0,
                body = "",
                error = msg,
                resolvedVia = lastResolutionSource[host] ?: "failed",
                elapsedMs = elapsed
            )
        }
    }

    fun inspectDeviceNetworkState(context: Context): JSONObject {
        val out = JSONObject()
        try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val network = cm?.activeNetwork
            val caps = if (network != null) cm.getNetworkCapabilities(network) else null
            val links = if (network != null) cm.getLinkProperties(network) else null

            val transports = mutableListOf<String>()
            if (caps != null) {
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) transports.add("Wi-Fi")
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) transports.add("Мобильная")
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) transports.add("Ethernet")
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) transports.add("VPN")
            }

            out.put("connected", caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))
            out.put("validated", caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true)
            out.put("vpnActive", caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true)
            out.put("transports", if (transports.isEmpty()) "Нет сети" else transports.joinToString(" + "))

            if (links != null) {
                val dnsList = links.dnsServers.mapNotNull { it.hostAddress }.filter { it.isNotBlank() }
                out.put("dnsServers", if (dnsList.isEmpty()) "Нет" else dnsList.joinToString(", "))
                val proxy = links.httpProxy
                out.put("httpProxy", if (proxy != null && !proxy.host.isNullOrBlank()) "${proxy.host}:${proxy.port}" else "Нет")
            } else {
                out.put("dnsServers", "Нет")
                out.put("httpProxy", "Нет")
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && links != null) {
                val privDns = links.privateDnsServerName
                out.put("privateDnsActive", links.isPrivateDnsActive)
                out.put("privateDnsHost", privDns ?: if (links.isPrivateDnsActive) "Авто/Системный" else "Выкл")
            } else {
                out.put("privateDnsActive", false)
                out.put("privateDnsHost", "N/A")
            }
            val vpnOn = caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
            val cellOn = caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
            val privDnsOn = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && links?.isPrivateDnsActive == true
            val nextDnsSet = configuredNextDnsProfileId.isNotEmpty()
            val orbotLocalSocks = isLocalOrbotSocksReachable()
            val orbotModeOn = isOrbotSocksEnabled(context)

            val ispPrivacyMode = when {
                orbotModeOn && orbotLocalSocks -> "ORBOT_SOCKS5_ACTIVE"
                orbotModeOn && !orbotLocalSocks -> "ORBOT_SOCKS5_OFFLINE_BLOCKED"
                vpnOn -> "VPN_TUNNEL_MASKED"
                orbotLocalSocks -> "ORBOT_LISTENING_USE_VPN"
                nextDnsSet || privDnsOn || cellOn -> "TLS13_DOH_SHIELD_SNI_VISIBLE"
                else -> "STANDARD_HTTPS"
            }

            out.put("nextDnsHost", configuredNextDnsHost)
            out.put("nextDnsProfileId", configuredNextDnsProfileId)
            out.put("cellularActive", cellOn)
            out.put("orbotSocksEnabled", orbotModeOn)
            out.put("orbotSocksReachable", orbotLocalSocks)
            out.put("ispPrivacyMode", ispPrivacyMode)
            out.put("perProviderPoolsCount", providerPools.size)
        } catch (e: Exception) {
            out.put("connected", false)
            out.put("error", e.message ?: "Ошибка чтения сети")
        }
        return out
    }

    fun probeHostResolution(hostname: String): JSONObject {
        val out = JSONObject().put("host", hostname)
        val sysStart = SystemClock.elapsedRealtime()
        if (orbotSocksEnabled) {
            out.put("systemOk", false)
            out.put("systemError", "Изолировано: включён Orbot SOCKS5")
            out.put("systemMs", 0L)
        } else {
            try {
                val sysAddrs = resolveSystemDnsOnly(hostname)
                out.put("systemOk", true)
                out.put("systemIp", sysAddrs.firstOrNull()?.hostAddress ?: "")
                out.put("systemMs", SystemClock.elapsedRealtime() - sysStart)
            } catch (e: Exception) {
                out.put("systemOk", false)
                out.put("systemError", e.message ?: "System DNS failed")
                out.put("systemMs", SystemClock.elapsedRealtime() - sysStart)
            }
        }

        val profileId = configuredNextDnsProfileId
        if (profileId.isNotEmpty()) {
            val ndStart = SystemClock.elapsedRealtime()
            try {
                val (ndAddrs, _) = resolveViaNextDnsOnly(hostname)
                out.put("nextDnsOk", true)
                out.put("nextDnsProfile", profileId)
                out.put("nextDnsIp", ndAddrs.firstOrNull()?.hostAddress ?: "")
                out.put("nextDnsMs", SystemClock.elapsedRealtime() - ndStart)
            } catch (e: Exception) {
                out.put("nextDnsOk", false)
                out.put("nextDnsProfile", profileId)
                out.put("nextDnsError", e.message ?: "NextDNS failed")
                out.put("nextDnsMs", SystemClock.elapsedRealtime() - ndStart)
            }
        }

        val dohStart = SystemClock.elapsedRealtime()
        try {
            val (dohAddrs, src) = resolveViaDohOnly(hostname, bypassCooldown = true)
            out.put("dohOk", true)
            out.put("dohSource", src)
            out.put("dohIp", dohAddrs.firstOrNull()?.hostAddress ?: "")
            out.put("dohMs", SystemClock.elapsedRealtime() - dohStart)
        } catch (e: Exception) {
            out.put("dohOk", false)
            out.put("dohError", e.message ?: "DoH failed")
            out.put("dohMs", SystemClock.elapsedRealtime() - dohStart)
        }
        return out
    }

    fun isPrivateOrRestrictedAddress(addr: InetAddress): Boolean {
        if (addr.isAnyLocalAddress ||
            addr.isLoopbackAddress ||
            addr.isLinkLocalAddress ||
            addr.isSiteLocalAddress ||
            addr.isMulticastAddress
        ) {
            return true
        }
        val bytes = addr.address
        if (bytes.size == 4) {
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            return when {
                b0 == 0 -> true // 0.0.0.0/8
                b0 == 10 -> true // 10.0.0.0/8
                b0 == 127 -> true // 127.0.0.0/8
                b0 == 169 && b1 == 254 -> true // 169.254.0.0/16 link-local / cloud metadata
                b0 == 172 && b1 in 16..31 -> true // 172.16.0.0/12
                b0 == 192 && b1 == 168 -> true // 192.168.0.0/16
                b0 == 100 && b1 in 64..127 -> true // 100.64.0.0/10 CGNAT
                b0 >= 224 -> true // multicast / reserved
                else -> false
            }
        }
        if (bytes.size == 16) {
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            // fc00::/7 Unique Local Addresses, fe80::/10 Link-local, ff00::/8 Multicast
            if ((b0 and 0xFE) == 0xFC) return true
            if (b0 == 0xFE && (b1 and 0xC0) == 0x80) return true
            if (b0 == 0xFF) return true
        }
        return false
    }

    /**
     * Validates custom OpenAI-compatible AI endpoint URL against non-HTTPS schemes and SSRF hosts.
     * When allowLoopback is true, permits ONLY literal 127.0.0.1 (http or https) for local Termux LLM servers,
     * while continuing to reject all other private/internal CIDRs and domains.
     * Returns null when valid, or a localized error message when rejected.
     */
    fun checkCustomAiEndpoint(rawUrl: String, allowLoopback: Boolean = false): String? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return "URL эндпоинта пуст"
        val parsed = runCatching { java.net.URI(trimmed) }.getOrNull()
            ?: return "Некорректный формат URL"
        val scheme = parsed.scheme?.lowercase() ?: ""
        if (!parsed.rawUserInfo.isNullOrEmpty()) {
            return "Учётные данные в URL запрещены"
        }
        val rawHost = (parsed.host ?: "").trim().lowercase().trimEnd('.')
        if (rawHost.isEmpty()) {
            return "Отсутствует домен в URL"
        }
        val hostNoBrackets = rawHost.removePrefix("[").removeSuffix("]")
        val isLiteralLoopback = hostNoBrackets == "127.0.0.1"
        if (allowLoopback && isLiteralLoopback) {
            if (scheme != "http" && scheme != "https") {
                return "Для 127.0.0.1 разрешены только HTTP или HTTPS"
            }
            if (parsed.port != -1 && parsed.port !in 1..65535) {
                return "Некорректный порт локального сервера"
            }
            return null
        }

        if (scheme != "https") {
            return "Разрешён только защищённый HTTPS (получено: ${scheme.ifEmpty { "none" }})"
        }
        if (hostNoBrackets == "localhost" ||
            hostNoBrackets.endsWith(".localhost") ||
            hostNoBrackets.endsWith(".local") ||
            hostNoBrackets.endsWith(".internal") ||
            hostNoBrackets.endsWith(".lan") ||
            hostNoBrackets.endsWith(".home") ||
            hostNoBrackets.endsWith(".corp")
        ) {
            return "Локальные и внутренние домены запрещены ($hostNoBrackets)"
        }
        // Reject numeric/literal IPs pointing to loopback, private, link-local, metadata ranges
        val looksLikeIp = hostNoBrackets.all { it.isDigit() || it == '.' } ||
            hostNoBrackets.contains(':') ||
            hostNoBrackets.startsWith("0x", ignoreCase = true)
        if (looksLikeIp) {
            val parsedIp = runCatching { InetAddress.getByName(hostNoBrackets) }.getOrNull()
                ?: return "Недопустимый IP-адрес хоста"
            if (isPrivateOrRestrictedAddress(parsedIp)) {
                return "Приватные/локальные IP-адреса запрещены ($hostNoBrackets)"
            }
        }
        return null
    }

    fun postOpenAiCompatJson(
        endpointUrl: String,
        bearerKey: String,
        jsonBody: String,
        connectTimeoutMs: Int = 10_000,
        readTimeoutMs: Int = 28_000,
        callTimeoutMs: Int = 30_000,
        allowLoopback: Boolean = false,
        expectedProvider: String = ""
    ): HttpResponse {
        val cleanUrl = endpointUrl.trim()
        val cleanKey = bearerKey.trim()
        val urlErr = checkCustomAiEndpoint(cleanUrl, allowLoopback = allowLoopback)
        if (urlErr != null) {
            return HttpResponse(ok = false, status = 400, body = "", error = urlErr)
        }
        val parsed = runCatching { java.net.URL(cleanUrl) }.getOrNull()
            ?: return HttpResponse(ok = false, status = 400, body = "", error = "Некорректный URL")
        val host = parsed.host.lowercase()
        val isLocalTermuxLoopback = allowLoopback && host == "127.0.0.1"
        val isAnonymousPublicHost = host == "oai.endpoints.kepler.ai.cloud.ovh.net" ||
            host.endsWith(".kepler.ai.cloud.ovh.net")

        if (!isLocalTermuxLoopback && !isAnonymousPublicHost && cleanKey.isEmpty()) {
            return HttpResponse(ok = false, status = 401, body = "", error = "Ключ резервного провайдера не задан")
        }

        if (!isLocalTermuxLoopback) {
            val pinErr = AiModelPolicy.validateKeyHostPinning(host, cleanKey, expectedProvider)
            if (pinErr != null) {
                return HttpResponse(
                    ok = false,
                    status = 403,
                    body = "",
                    error = pinErr,
                    resolvedVia = "host-pinning-blocked"
                )
            }
            resolveAndVerifyPublicHostBeforeRequest(host)?.let { blocked -> return blocked }
        }

        val finalBody = if (AiModelPolicy.requiresContextTrim6000(cleanUrl)) {
            runCatching {
                val obj = JSONObject(jsonBody)
                val msgs = obj.optJSONArray("messages")
                if (msgs != null) {
                    obj.put("messages", AiModelPolicy.trimMessagesToTokenBudget(msgs, 6000))
                    obj.toString()
                } else {
                    jsonBody
                }
            }.getOrDefault(jsonBody)
        } else {
            jsonBody
        }

        val headers = LinkedHashMap<String, String>()
        if (cleanKey.isNotEmpty()) {
            headers["Authorization"] = "Bearer $cleanKey"
        }

        if (isLocalTermuxLoopback) {
            val started = SystemClock.elapsedRealtime()
            if (!isLoopbackEndpointReachable(cleanUrl, 250)) {
                lastResolutionSource["127.0.0.1"] = "loopback-preflight-failed"
                return HttpResponse(
                    ok = false,
                    status = 0,
                    body = "",
                    error = "Локальный сервер 127.0.0.1 не отвечает (быстрый TCP-preflight)",
                    resolvedVia = "loopback-preflight-failed",
                    elapsedMs = SystemClock.elapsedRealtime() - started
                )
            }
            val localClient = OkHttpClient.Builder()
                .followRedirects(false)
                .followSslRedirects(false)
                .connectTimeout(minOf(connectTimeoutMs, 2_500).toLong(), TimeUnit.MILLISECONDS)
                .readTimeout(readTimeoutMs.toLong(), TimeUnit.MILLISECONDS)
                .writeTimeout(15, TimeUnit.SECONDS)
                .apply {
                    if (callTimeoutMs > 0) {
                        callTimeout(callTimeoutMs.toLong(), TimeUnit.MILLISECONDS)
                    }
                }
                .build()
            val mediaType = "application/json; charset=UTF-8".toMediaType()
            val builder = Request.Builder()
                .url(cleanUrl)
                .header("Accept", "application/json")
                .header("User-Agent", pickStealthUserAgent("termux_local", "127.0.0.1"))
                .post(finalBody.toRequestBody(mediaType))
            applyHeadersAndWipe(builder, headers)
            lastResolutionSource["127.0.0.1"] = "termux-loopback"
            return executeCall(localClient, builder.build(), "127.0.0.1", cleanUrl, started)
        }

        val isZaiHost = host == "api.z.ai" || host.endsWith(".z.ai") ||
            host == "open.bigmodel.cn" || host.endsWith(".bigmodel.cn")
        if (isZaiHost) {
            zaiSemaphore.acquire()
            try {
                var resp = postJson(
                    urlString = cleanUrl,
                    jsonBody = finalBody,
                    headers = headers,
                    connectTimeoutMs = connectTimeoutMs,
                    readTimeoutMs = readTimeoutMs,
                    callTimeoutMs = callTimeoutMs,
                    expectedProvider = expectedProvider
                )
                if (!resp.ok && (resp.status == 429 || resp.body.contains("\"1305\""))) {
                    runCatching { Thread.sleep(850L) }
                    resp = postJson(
                        urlString = cleanUrl,
                        jsonBody = finalBody,
                        headers = headers,
                        connectTimeoutMs = connectTimeoutMs,
                        readTimeoutMs = readTimeoutMs,
                        callTimeoutMs = callTimeoutMs,
                        expectedProvider = expectedProvider
                    )
                }
                return resp
            } finally {
                zaiSemaphore.release()
            }
        }

        return postJson(
            urlString = cleanUrl,
            jsonBody = finalBody,
            headers = headers,
            connectTimeoutMs = connectTimeoutMs,
            readTimeoutMs = readTimeoutMs,
            callTimeoutMs = callTimeoutMs,
            expectedProvider = expectedProvider
        )
    }

    fun postMultipartAudio(
        endpointUrl: String,
        bearerKey: String,
        audioFile: File,
        audioMediaType: String = "audio/wav",
        extraFields: Map<String, String> = emptyMap(),
        connectTimeoutMs: Int = 8_000,
        readTimeoutMs: Int = 22_000,
        callTimeoutMs: Int = 25_000,
        allowLoopback: Boolean = false,
        expectedProvider: String = ""
    ): HttpResponse {
        val started = SystemClock.elapsedRealtime()
        val cleanUrl = endpointUrl.trim()
        val cleanKey = bearerKey.trim()
        val urlErr = checkCustomAiEndpoint(cleanUrl, allowLoopback = allowLoopback)
        if (urlErr != null) {
            return HttpResponse(ok = false, status = 400, body = "", error = urlErr)
        }
        val parsed = runCatching { java.net.URL(cleanUrl) }.getOrNull()
            ?: return HttpResponse(ok = false, status = 400, body = "", error = "Некорректный URL")
        val host = parsed.host.lowercase()
        val isLocalLoop = allowLoopback && host == "127.0.0.1"
        if (!isLocalLoop && cleanKey.isEmpty()) {
            return HttpResponse(ok = false, status = 401, body = "", error = "API-ключ для STT не задан")
        }
        if (!isLocalLoop) {
            val pinErr = AiModelPolicy.validateKeyHostPinning(host, cleanKey, expectedProvider)
            if (pinErr != null) {
                return HttpResponse(
                    ok = false,
                    status = 403,
                    body = "",
                    error = pinErr,
                    resolvedVia = "host-pinning-blocked"
                )
            }
        }
        if (!audioFile.exists() || !audioFile.isFile || audioFile.length() <= 44L) {
            return HttpResponse(ok = false, status = 400, body = "", error = "Пустой аудио-файл")
        }

        if (!isLocalLoop) {
            resolveAndVerifyPublicHostBeforeRequest(host)?.let { blocked -> return blocked }
        } else if (!isLoopbackEndpointReachable(cleanUrl, 250)) {
            return HttpResponse(
                ok = false,
                status = 0,
                body = "",
                error = "Локальный сервер 127.0.0.1 не отвечает (быстрый TCP-preflight)",
                resolvedVia = "loopback-preflight-failed",
                elapsedMs = SystemClock.elapsedRealtime() - started
            )
        } else if (!isLoopbackEndpointReachable(cleanUrl, 250)) {
            return HttpResponse(
                ok = false,
                status = 0,
                body = "",
                error = "Локальный сервер 127.0.0.1 не отвечает (быстрый TCP-preflight)",
                resolvedVia = "loopback-preflight-failed",
                elapsedMs = SystemClock.elapsedRealtime() - started
            )
        }

        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart(
                "file",
                audioFile.name,
                audioFile.asRequestBody(audioMediaType.toMediaType())
            )
        extraFields.forEach { (k, v) ->
            multipart.addFormDataPart(k, v)
        }

        val provKey = AiModelPolicy.resolveProviderFromUrlOrTag(host, expectedProvider)
        val builder = Request.Builder()
            .url(cleanUrl)
            .header("Accept", "application/json")
            .header("User-Agent", pickStealthUserAgent(provKey, host))
            .header("Cache-Control", "no-store")
            .header("Pragma", "no-cache")
            .post(multipart.build())
        if (cleanKey.isNotEmpty()) {
            applyHeadersAndWipe(builder, mapOf("Authorization" to "Bearer $cleanKey"))
        }

        val client = if (isLocalLoop) {
            OkHttpClient.Builder()
                .cookieJar(CookieJar.NO_COOKIES)
                .followRedirects(false)
                .followSslRedirects(false)
                .connectTimeout(connectTimeoutMs.toLong(), TimeUnit.MILLISECONDS)
                .readTimeout(readTimeoutMs.toLong(), TimeUnit.MILLISECONDS)
                .writeTimeout(15, TimeUnit.SECONDS)
                .callTimeout(callTimeoutMs.toLong(), TimeUnit.MILLISECONDS)
                .build()
        } else {
            buildClientForProvider(provKey, host, connectTimeoutMs, readTimeoutMs, callTimeoutMs)
        }
        return executeCall(client, builder.build(), host, cleanUrl, started)
    }
}
