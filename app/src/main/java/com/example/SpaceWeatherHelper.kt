package com.example

import org.json.JSONArray
import org.json.JSONObject

object SpaceWeatherHelper {

    private const val NOAA_FORECAST_URL = "https://services.swpc.noaa.gov/products/noaa-planetary-k-index-forecast.json"
    private const val NOAA_OBSERVED_URL = "https://services.swpc.noaa.gov/products/noaa-planetary-k-index.json"

    fun isValidNoaaKpPayload(raw: String): Boolean {
        val t = raw.trim()
        if (!t.startsWith("[")) return false
        return try {
            val arr = JSONArray(t)
            if (arr.length() < 1) return false
            val first = arr.opt(0)
            when (first) {
                is JSONArray -> {
                    if (arr.length() < 2) return false
                    val headerText = first.toString().lowercase()
                    headerText.contains("time_tag") && headerText.contains("kp")
                }
                is JSONObject -> first.has("time_tag") && (first.has("Kp") || first.has("kp") || first.has("kp_index"))
                else -> false
            }
        } catch (_: Exception) {
            false
        }
    }

    fun fetchKpForecastWithFallback(): JSONObject {
        val primary = ResilientNetwork.get(
            urlString = NOAA_FORECAST_URL,
            connectTimeoutMs = 10_000,
            readTimeoutMs = 12_000
        )
        if (primary.ok && isValidNoaaKpPayload(primary.body)) {
            return JSONObject()
                .put("ok", true)
                .put("source", "NOAA SWPC Forecast")
                .put("via", primary.resolvedVia)
                .put("body", primary.body)
        }

        val fallback = ResilientNetwork.get(
            urlString = NOAA_OBSERVED_URL,
            connectTimeoutMs = 10_000,
            readTimeoutMs = 12_000
        )
        if (fallback.ok && isValidNoaaKpPayload(fallback.body)) {
            return JSONObject()
                .put("ok", true)
                .put("source", "NOAA SWPC Observed")
                .put("via", fallback.resolvedVia)
                .put("observedOnly", true)
                .put("body", fallback.body)
        }

        val err = primary.error.ifBlank { fallback.error }.ifBlank { "HTTP ${primary.status}/${fallback.status}" }
        return JSONObject()
            .put("ok", false)
            .put("status", if (primary.status > 0) primary.status else fallback.status)
            .put("error", err)
    }

    fun probeNoaaDiagnostic(): JSONObject {
        val resp = ResilientNetwork.get(
            urlString = NOAA_FORECAST_URL,
            connectTimeoutMs = 8_000,
            readTimeoutMs = 10_000
        )
        return JSONObject()
            .put("ok", resp.ok && isValidNoaaKpPayload(resp.body))
            .put("status", resp.status)
            .put("via", resp.resolvedVia)
            .put("ms", resp.elapsedMs)
            .put("error", resp.error)
    }
}
