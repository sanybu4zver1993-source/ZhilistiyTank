package com.example

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File
import java.security.MessageDigest

object AirAlertHelper {

    private const val REGIONS_CACHE_TTL_MS = 24L * 60L * 60L * 1000L
    private const val ALERTS_COALESCE_MS = 5_000L
    private const val SIREN_OUTAGE_COOLDOWN_MS = 3L * 60L * 1000L

    private data class CityMatcher(
        val cityKey: String,
        val stateExact: String,
        val districtExact: String,
        val communityExacts: List<String>
    )

    private val CITY_MATCHERS = listOf(
        CityMatcher(
            cityKey = "Чернигов",
            stateExact = "чернігівська область",
            districtExact = "чернігівський район",
            communityExacts = listOf(
                "чернігівська територіальна громада",
                "чернігівська міська територіальна громада",
                "м. чернігів"
            )
        ),
        CityMatcher(
            cityKey = "Киев",
            stateExact = "м. київ",
            districtExact = "",
            communityExacts = listOf("м. київ")
        ),
        CityMatcher(
            cityKey = "Сумы",
            stateExact = "сумська область",
            districtExact = "сумський район",
            communityExacts = listOf("сумська територіальна громада", "м. суми")
        ),
        CityMatcher(
            cityKey = "Харьков",
            stateExact = "харківська область",
            districtExact = "харківський район",
            communityExacts = listOf("харківська територіальна громада", "м. харків")
        ),
        CityMatcher(
            cityKey = "Днепр",
            stateExact = "дніпропетровська область",
            districtExact = "дніпровський район",
            communityExacts = listOf("дніпровська територіальна громада", "м. дніпро")
        ),
        CityMatcher(
            cityKey = "Одесса",
            stateExact = "одеська область",
            districtExact = "одеський район",
            communityExacts = listOf("одеська територіальна громада", "м. одеса")
        ),
        CityMatcher(
            cityKey = "Львов",
            stateExact = "львівська область",
            districtExact = "львівський район",
            communityExacts = listOf("львівська територіальна громада", "м. львів")
        )
    )

    @Volatile
    private var cachedRegionsIndex: JSONObject? = null

    @Volatile
    private var cachedRegionsAtMs: Long = 0L

    @Volatile
    private var lastSirenFailedAtMs: Long = 0L

    @Volatile
    private var lastSirenFailReason: String = ""

    private val regionsLock = Any()

    fun isValidJsonPayload(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || (trimmed[0] != '{' && trimmed[0] != '[')) return false
        return try {
            val parsed = JSONTokener(trimmed).nextValue()
            parsed is JSONObject || parsed is JSONArray
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Parses `https://siren.pp.ua/api/v3/regions` (`{"states": [...]}`) into a compact lookup
     * map `{ "Чернигов": { communityId, communityName, districtId, districtName, stateId, stateName }, ... }`.
     */
    fun parseSirenRegionsIndex(regionsJson: String): JSONObject {
        val out = JSONObject()
        val trimmed = regionsJson.trim()
        if (trimmed.isEmpty()) return out

        val rootObj = try {
            val v = JSONTokener(trimmed).nextValue()
            when (v) {
                is JSONObject -> v
                is JSONArray -> JSONObject().put("states", v)
                else -> return out
            }
        } catch (_: Exception) {
            return out
        }

        val states = rootObj.optJSONArray("states") ?: rootObj.optJSONArray("regions") ?: return out

        for (i in 0 until states.length()) {
            val stateNode = states.optJSONObject(i) ?: continue
            val stateName = stateNode.optString("regionName", "").trim()
            val stateLower = stateName.lowercase()
            val stateId = stateNode.optString("regionId", "").trim()

            for (matcher in CITY_MATCHERS) {
                if (stateLower == matcher.stateExact) {
                    val entry = JSONObject()
                    entry.put("stateId", stateId)
                    entry.put("stateName", stateName)
                    if (matcher.communityExacts.contains(stateLower)) {
                        entry.put("communityId", stateId)
                        entry.put("communityName", stateName)
                    }
                    collectChildMatches(stateNode.optJSONArray("regionChildIds"), matcher, entry)
                    out.put(matcher.cityKey, entry)
                }
            }
        }
        return out
    }

    private fun collectChildMatches(children: JSONArray?, matcher: CityMatcher, entry: JSONObject) {
        if (children == null) return
        for (i in 0 until children.length()) {
            val node = children.optJSONObject(i) ?: continue
            val name = node.optString("regionName", "").trim()
            val lower = name.lowercase()
            val id = node.optString("regionId", "").trim()
            val type = node.optString("regionType", "").trim()

            if (matcher.districtExact.isNotEmpty() && lower == matcher.districtExact &&
                (type.isEmpty() || type.equals("District", ignoreCase = true))
            ) {
                entry.put("districtId", id)
                entry.put("districtName", name)
            }
            if (matcher.communityExacts.contains(lower) &&
                (type.isEmpty() || type.equals("Community", ignoreCase = true))
            ) {
                entry.put("communityId", id)
                entry.put("communityName", name)
            }

            val subChildren = node.optJSONArray("regionChildIds")
            if (subChildren != null && subChildren.length() > 0) {
                collectChildMatches(subChildren, matcher, entry)
            }
        }
    }

    private val fetchLock = Any()

    @Volatile
    private var lastFetchAtMs: Long = 0L

    @Volatile
    private var lastTokenHash: String = ""

    @Volatile
    private var lastResultJson: String? = null

    @Volatile
    private var lastAlertsInUaModified: String? = null

    @Volatile
    private var lastAlertsInUaBody: String? = null

    private fun isValidSirenEntry(obj: JSONObject?): Boolean {
        if (obj == null) return false
        if (obj.has("error") && !obj.has("regionId") && !obj.has("regionName") && !obj.has("activeAlerts") && !obj.has("active")) {
            return false
        }
        val nested = obj.optJSONArray("activeAlerts")
        if (nested != null) {
            for (i in 0 until nested.length()) {
                val sub = nested.optJSONObject(i) ?: return false
                if (!isValidSirenEntry(sub)) return false
            }
        }
        return obj.has("regionId") ||
            obj.has("regionName") ||
            obj.has("regionType") ||
            obj.has("activeAlerts") ||
            obj.has("active") ||
            obj.has("lastUpdate") ||
            obj.has("changed")
    }

    fun isValidSirenAlertsPayload(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return false
        return try {
            val parsed = JSONTokener(trimmed).nextValue()
            when (parsed) {
                is JSONArray -> {
                    for (i in 0 until parsed.length()) {
                        val item = parsed.optJSONObject(i) ?: return false
                        if (!isValidSirenEntry(item)) return false
                    }
                    true
                }
                is JSONObject -> {
                    if (parsed.has("error") && !parsed.has("activeAlerts") && !parsed.has("alerts")) {
                        return false
                    }
                    val arr = parsed.optJSONArray("activeAlerts") ?: parsed.optJSONArray("alerts") ?: return false
                    for (i in 0 until arr.length()) {
                        val item = arr.optJSONObject(i) ?: return false
                        if (!isValidSirenEntry(item)) return false
                    }
                    true
                }
                else -> false
            }
        } catch (_: Exception) {
            false
        }
    }

    fun isValidAlertsInUaPayload(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return false
        return try {
            val obj = JSONObject(trimmed)
            if (obj.has("error") && !obj.has("alerts")) return false
            val arr = obj.optJSONArray("alerts") ?: return false
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: return false
                if (item.has("error") && !item.has("location_title") && !item.has("location_uid")) {
                    return false
                }
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun isValidUbillingPayload(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return false
        return try {
            val obj = JSONObject(trimmed)
            if (obj.has("error") && !obj.has("states") && !obj.has("state")) return false
            obj.optJSONObject("states") != null || obj.optJSONObject("state") != null
        } catch (_: Exception) {
            false
        }
    }

    private fun getOrFetchSirenRegionsIndex(context: Context?): JSONObject {
        val now = System.currentTimeMillis()
        cachedRegionsIndex?.let { cached ->
            if (cached.length() > 0 && (now - cachedRegionsAtMs) < REGIONS_CACHE_TTL_MS) {
                return cached
            }
        }
        synchronized(regionsLock) {
            cachedRegionsIndex?.let { cached ->
                if (cached.length() > 0 && (System.currentTimeMillis() - cachedRegionsAtMs) < REGIONS_CACHE_TTL_MS) {
                    return cached
                }
            }
            val cacheFile = context?.let { File(it.filesDir, "siren_regions_cache.json") }
            if (cacheFile != null && cacheFile.exists() &&
                (System.currentTimeMillis() - cacheFile.lastModified()) < REGIONS_CACHE_TTL_MS
            ) {
                try {
                    val diskObj = JSONObject(cacheFile.readText(Charsets.UTF_8))
                    val validStructure = diskObj.length() > 0 && diskObj.keys().asSequence().all { key ->
                        diskObj.optJSONObject(key) != null
                    }
                    if (validStructure) {
                        cachedRegionsIndex = diskObj
                        cachedRegionsAtMs = cacheFile.lastModified()
                        return diskObj
                    }
                    runCatching { cacheFile.delete() }
                } catch (_: Exception) {
                    runCatching { cacheFile.delete() }
                }
            }
            val res = httpGet("https://siren.pp.ua/api/v3/regions", null, 6_000, 8_000)
            if (res.first in 200..299 && isValidJsonPayload(res.second)) {
                val parsed = parseSirenRegionsIndex(res.second)
                if (parsed.length() > 0) {
                    cachedRegionsIndex = parsed
                    cachedRegionsAtMs = System.currentTimeMillis()
                    if (cacheFile != null) {
                        val tmpFile = File(cacheFile.parentFile, "${cacheFile.name}.tmp")
                        try {
                            tmpFile.writeText(parsed.toString(), Charsets.UTF_8)
                            if (!tmpFile.renameTo(cacheFile)) {
                                cacheFile.writeText(parsed.toString(), Charsets.UTF_8)
                            }
                        } catch (_: Throwable) {
                            runCatching { tmpFile.delete() }
                        } finally {
                            if (tmpFile.exists()) {
                                runCatching { tmpFile.delete() }
                            }
                        }
                    }
                    return parsed
                }
            }
            return cachedRegionsIndex ?: JSONObject()
        }
    }

    internal fun sha256Prefix(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }

    internal fun isResponseOk(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return false
        return runCatching { JSONObject(raw).optBoolean("ok", false) }.getOrDefault(false)
    }

    fun fetchAlertsWithFallback(alertsInUaToken: String, context: Context? = null): String {
        val token = alertsInUaToken.trim()
        val tokenKey = if (token.isEmpty()) "" else sha256Prefix(token)
        synchronized(fetchLock) {
            val now = System.currentTimeMillis()
            val prev = lastResultJson
            if (prev != null && isResponseOk(prev) && tokenKey == lastTokenHash && (now - lastFetchAtMs) < ALERTS_COALESCE_MS) {
                return prev
            }

            val fresh = fetchAlertsUncoalesced(token, context)
            if (isResponseOk(fresh)) {
                lastResultJson = fresh
                lastTokenHash = tokenKey
                lastFetchAtMs = System.currentTimeMillis()
            } else {
                lastResultJson = null
            }
            return fresh
        }
    }

    private fun fetchAlertsUncoalesced(token: String, context: Context?): String {
        var fallbackNote = ""

        if (token.isNotEmpty()) {
            val extraHeaders = mutableMapOf<String, String>()
            val cachedMod = lastAlertsInUaModified
            val cachedBody = lastAlertsInUaBody
            if (!cachedMod.isNullOrBlank() && !cachedBody.isNullOrBlank()) {
                extraHeaders["If-Modified-Since"] = cachedMod
            }
            val alertsInUaRes = httpGetEx(
                urlString = "https://api.alerts.in.ua/v1/alerts/active.json",
                bearerToken = token,
                connectMs = 8_000,
                readMs = 10_000,
                extraHeaders = extraHeaders
            )
            if (alertsInUaRes.status == 304 && !cachedBody.isNullOrBlank() && isValidAlertsInUaPayload(cachedBody)) {
                return JSONObject()
                    .put("ok", true)
                    .put("source", "alerts.in.ua")
                    .put("via", alertsInUaRes.resolvedVia)
                    .put("body", cachedBody)
                    .toString()
            }
            if (alertsInUaRes.ok && isValidAlertsInUaPayload(alertsInUaRes.body)) {
                if (alertsInUaRes.lastModified.isNotBlank()) {
                    lastAlertsInUaModified = alertsInUaRes.lastModified
                    lastAlertsInUaBody = alertsInUaRes.body
                }
                return JSONObject()
                    .put("ok", true)
                    .put("source", "alerts.in.ua")
                    .put("via", alertsInUaRes.resolvedVia)
                    .put("body", alertsInUaRes.body)
                    .toString()
            }
            lastAlertsInUaModified = null
            lastAlertsInUaBody = null
            fallbackNote = "alerts.in.ua недоступен (${if (alertsInUaRes.status > 0) "код ${alertsInUaRes.status}" else alertsInUaRes.error.ifBlank { "сеть" }})"
        } else {
            lastAlertsInUaModified = null
            lastAlertsInUaBody = null
        }

        val nowMs = System.currentTimeMillis()
        val sirenInCooldown = lastSirenFailedAtMs > 0L && (nowMs - lastSirenFailedAtMs) in 0L until SIREN_OUTAGE_COOLDOWN_MS
        val sirenFailNote: String
        if (!sirenInCooldown) {
            // Primary keyless radar with city/district/hromada precision: siren.pp.ua
            val regionsIndex = getOrFetchSirenRegionsIndex(context)
            val sirenRes = httpGetEx(
                urlString = "https://siren.pp.ua/api/v3/alerts",
                bearerToken = null,
                connectMs = 8_000,
                readMs = 10_000
            )
            if (sirenRes.ok && isValidSirenAlertsPayload(sirenRes.body)) {
                lastSirenFailedAtMs = 0L
                lastSirenFailReason = ""
                return JSONObject()
                    .put("ok", true)
                    .put("source", "siren.pp.ua")
                    .put("via", sirenRes.resolvedVia)
                    .put("regionsIndex", regionsIndex)
                    .put("body", sirenRes.body)
                    .apply {
                        if (fallbackNote.isNotEmpty()) put("note", fallbackNote)
                    }
                    .toString()
            }

            sirenFailNote = if (sirenRes.status > 0) {
                "siren.pp.ua HTTP ${sirenRes.status}"
            } else {
                "siren.pp.ua: ${sirenRes.error.ifBlank { "недоступен" }}"
            }
            if (sirenRes.status == 0 || sirenRes.status >= 500) {
                lastSirenFailedAtMs = System.currentTimeMillis()
                lastSirenFailReason = sirenFailNote
            }
        } else {
            sirenFailNote = lastSirenFailReason.ifBlank { "siren.pp.ua пауза (таймаут)" }
        }

        // Automatic fallback radar (oblast precision): ubilling.net.ua
        val ubillingRes = httpGetEx(
            urlString = "https://ubilling.net.ua/aerialalerts/",
            bearerToken = null,
            connectMs = 8_000,
            readMs = 10_000
        )
        if (ubillingRes.ok && isValidUbillingPayload(ubillingRes.body)) {
            val combinedNote = listOf(fallbackNote, sirenFailNote).filter { it.isNotEmpty() }.joinToString("; ")
            return JSONObject()
                .put("ok", true)
                .put("source", "ubilling.net.ua")
                .put("via", ubillingRes.resolvedVia)
                .put("body", ubillingRes.body)
                .apply {
                    if (combinedNote.isNotEmpty()) put("note", combinedNote)
                }
                .toString()
        }

        val ubillingFailNote = if (ubillingRes.status > 0) {
            "ubilling HTTP ${ubillingRes.status}"
        } else {
            "ubilling: ${ubillingRes.error.ifBlank { "недоступен" }}"
        }

        return JSONObject()
            .put("ok", false)
            .put("status", ubillingRes.status)
            .put("error", "$sirenFailNote | $ubillingFailNote")
            .toString()
    }

    private fun httpGetEx(
        urlString: String,
        bearerToken: String?,
        connectMs: Int,
        readMs: Int,
        extraHeaders: Map<String, String> = emptyMap()
    ): ResilientNetwork.HttpResponse {
        val headers = mutableMapOf<String, String>()
        if (!bearerToken.isNullOrBlank()) {
            headers["Authorization"] = "Bearer $bearerToken"
        }
        headers.putAll(extraHeaders)
        return ResilientNetwork.get(
            urlString = urlString,
            headers = headers,
            connectTimeoutMs = connectMs,
            readTimeoutMs = readMs
        )
    }

    private fun httpGet(
        urlString: String,
        bearerToken: String?,
        connectMs: Int,
        readMs: Int
    ): Pair<Int, String> {
        val res = httpGetEx(urlString, bearerToken, connectMs, readMs)
        return res.status to res.body
    }
}
