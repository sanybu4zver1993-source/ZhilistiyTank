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
import okhttp3.TlsVersion
import org.json.JSONObject
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URLEncoder
import java.net.UnknownHostException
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
    private const val TAG = "VeinyTankNet"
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

    private fun isLocalOrbotSocksReachable(): Boolean {
        return runCatching {
            Socket().use { s ->
                s.connect(InetSocketAddress("127.0.0.1", 9050), 80)
                true
            }
        }.getOrDefault(false)
    }

    fun resetAllProviderConnectionPools() {
        runCatching { httpClient.connectionPool.evictAll() }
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
            runCatching { httpClient.connectionPool.evictAll() }
            Log.d(TAG, "NextDNS profile updated: host=$configuredNextDnsHost id=$configuredNextDnsProfileId")
        }
    }

    fun getNextDnsHost(): String = configuredNextDnsHost
    fun getNextDnsProfileId(): String = configuredNextDnsProfileId

    fun init(context: Context) {
        val appCtx = context.applicationContext
        appContext = appCtx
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

    // Bootstrap DNS for dns.nextdns.io so NextDNS works even if ISP/HyperOS System DNS is completely down
    private val nextDnsBootstrapDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val clean = hostname.trim().lowercase()
            if (clean == "dns.nextdns.io" || clean.endsWith(".dns.nextdns.io")) {
                try {
                    val sys = Dns.SYSTEM.lookup(clean).filterNot { isSinkholeOrInvalid(it) }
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

    fun resolveSystemDnsOnly(hostname: String): List<InetAddress> {
        val future = dnsExecutor.submit(Callable {
            Dns.SYSTEM.lookup(hostname).filterNot { isSinkholeOrInvalid(it) }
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
                    if (!isSinkholeOrInvalid(addr)) addrs.add(addr)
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
        val call = dohBootstrapClient.newCall(req)
        activeCalls.add(call)
        try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw UnknownHostException("nextdns:$profileId($qType)=HTTP ${resp.code}")
                }
                val bytes = resp.body?.bytes() ?: throw UnknownHostException("nextdns:$profileId=empty body")
                val ips = parseDnsWireResponse(bytes)
                if (ips.isEmpty()) {
                    throw UnknownHostException("nextdns:$profileId($qType)=empty")
                }
                return ips to "nextdns:$profileId"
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
        val call = dohBootstrapClient.newCall(req)
        activeCalls.add(call)
        try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw UnknownHostException("$label($qType)=HTTP ${resp.code}")
                }
                val body = resp.body?.string().orEmpty()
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
                                    if (!isSinkholeOrInvalid(addr)) ips.add(addr)
                                } catch (_: Exception) {
                                }
                            }
                        }
                    }
                }
                if (ips.isEmpty()) {
                    throw UnknownHostException("$label($qType)=empty(dnsStatus=$status)")
                }
                return ips to "DoH $label"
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
            val cleanHost = hostname.trim().lowercase()
            val now = SystemClock.elapsedRealtime()
            val cached = dnsCache[cleanHost]
            if (cached != null && now < cached.expiresAtMs && cached.addresses.isNotEmpty()) {
                lastResolutionSource[cleanHost] = "${cached.via}(cached)"
                return cached.addresses
            }

            checkNetworkPrecondition()?.let { reason ->
                lastResolutionSource[cleanHost] = "no-network"
                throw UnknownHostException(reason)
            }

            // On Kyivstar/cellular without VPN or when personal NextDNS profile is set,
            // prefer encrypted DoH FIRST so plain UDP DNS never reveals AI hostnames to the cell tower.
            val preferEncryptedDnsFirst = configuredNextDnsProfileId.isNotEmpty() || isCellularWithoutVpn()
            if (preferEncryptedDnsFirst) {
                runCatching {
                    val (dohAddrs, source) = resolveViaDohOnly(cleanHost)
                    dnsCache[cleanHost] = CachedDnsEntry(dohAddrs, source, now + DOH_CACHE_TTL_MS)
                    lastResolutionSource[cleanHost] = source
                    return dohAddrs
                }
            }

            try {
                val sysAddrs = resolveSystemDnsOnly(cleanHost)
                dnsCache[cleanHost] = CachedDnsEntry(sysAddrs, "system", now + DOH_CACHE_TTL_MS)
                lastResolutionSource[cleanHost] = "system"
                return sysAddrs
            } catch (sysErr: UnknownHostException) {
                Log.w(TAG, "System DNS failed for $cleanHost (${sysErr.message}), falling back to parallel DoH...")
            }

            val (dohAddrs, source) = resolveViaDohOnly(cleanHost)
            dnsCache[cleanHost] = CachedDnsEntry(dohAddrs, source, now + DOH_CACHE_TTL_MS)
            lastResolutionSource[cleanHost] = source
            Log.d(TAG, "Resolved $cleanHost via $source -> ${dohAddrs.firstOrNull()?.hostAddress}")
            return dohAddrs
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
        return httpClient.newBuilder()
            .cookieJar(CookieJar.NO_COOKIES)
            .connectionPool(getOrCreateProviderPool(resolvedProv))
            .connectionSpecs(specList)
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(connectTimeoutMs.toLong(), TimeUnit.MILLISECONDS)
            .readTimeout(readTimeoutMs.toLong(), TimeUnit.MILLISECONDS)
            .apply {
                if (callTimeoutMs > 0) {
                    callTimeout(callTimeoutMs.toLong(), TimeUnit.MILLISECONDS)
                }
            }
            .build()
    }

    fun get(
        urlString: String,
        headers: Map<String, String> = emptyMap(),
        connectTimeoutMs: Int = 15_000,
        readTimeoutMs: Int = 25_000
    ): HttpResponse {
        val started = SystemClock.elapsedRealtime()
        val host = runCatching { java.net.URL(urlString).host.lowercase() }.getOrDefault("")
        val client = buildClientForProvider("get_$host", host, connectTimeoutMs, readTimeoutMs)

        val builder = Request.Builder()
            .url(urlString)
            .header("Accept", "application/json")
            .header("User-Agent", pickStealthUserAgent("get", host))
            .header("Cache-Control", "no-store")
            .header("Pragma", "no-cache")
            .get()
        headers.forEach { (k, v) -> builder.header(k, v) }

        return executeCall(client, builder.build(), host, urlString, started)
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
        expectedProvider: String = ""
    ): HttpResponse {
        val started = SystemClock.elapsedRealtime()
        val host = runCatching { java.net.URL(urlString).host.lowercase() }.getOrDefault("")
        val isLocalLoop = host == "127.0.0.1"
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

        return executeCall(client, builder.build(), host, urlString, started)
    }

    private fun executeCall(
        client: OkHttpClient,
        request: Request,
        host: String,
        urlString: String,
        startedAtMs: Long
    ): HttpResponse {
        return try {
            client.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                val elapsed = SystemClock.elapsedRealtime() - startedAtMs
                val via = lastResolutionSource[host] ?: "system"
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

            val ispPrivacyMode = when {
                vpnOn -> "VPN_TUNNEL_MASKED"
                orbotLocalSocks -> "ORBOT_LISTENING_USE_VPN"
                nextDnsSet || privDnsOn || cellOn -> "TLS13_DOH_SHIELD_SNI_VISIBLE"
                else -> "STANDARD_HTTPS"
            }

            out.put("nextDnsHost", configuredNextDnsHost)
            out.put("nextDnsProfileId", configuredNextDnsProfileId)
            out.put("cellularActive", cellOn)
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
            // DNS-level SSRF guard: ensure every resolved IP is public before sending Bearer key
            val resolved = runCatching { resilientDns.lookup(host) }.getOrElse { err ->
                return HttpResponse(
                    ok = false,
                    status = 0,
                    body = "",
                    error = err.message ?: "Ошибка DNS для $host",
                    resolvedVia = "dns-failed"
                )
            }
            if (resolved.any { isPrivateOrRestrictedAddress(it) }) {
                return HttpResponse(
                    ok = false,
                    status = 403,
                    body = "",
                    error = "Заблокирован доступ к приватному/локальному IP ($host)",
                    resolvedVia = "ssrf-blocked"
                )
            }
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
            val localClient = OkHttpClient.Builder()
                .followRedirects(false)
                .followSslRedirects(false)
                .connectTimeout(connectTimeoutMs.toLong(), TimeUnit.MILLISECONDS)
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
            val resolved = runCatching { resilientDns.lookup(host) }.getOrElse { err ->
                return HttpResponse(
                    ok = false,
                    status = 0,
                    body = "",
                    error = err.message ?: "Ошибка DNS для $host",
                    resolvedVia = "dns-failed"
                )
            }
            if (resolved.any { isPrivateOrRestrictedAddress(it) }) {
                return HttpResponse(
                    ok = false,
                    status = 403,
                    body = "",
                    error = "Заблокирован доступ к приватному/локальному IP ($host)",
                    resolvedVia = "ssrf-blocked"
                )
            }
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
