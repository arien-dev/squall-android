package com.aegischat.app.domain

/** First URL detection, map-link coordinate parsing and address/coordinate candidates. */
object LinkDetection {
    private val urlRegex = Regex("""\b(?:https?://|www\.)[^\s<>"']+""", RegexOption.IGNORE_CASE)
    private val trailing = charArrayOf('.', ',', '!', '?', ';', ':', ')', ']', '}', '"', '\'', '»', '“')

    fun firstUrl(text: String?): String? {
        if (text.isNullOrBlank()) return null
        val raw = urlRegex.find(text)?.value ?: return null
        var url = raw.trimEnd(*trailing)
        if (url.startsWith("www.", ignoreCase = true)) url = "https://$url"
        return url.takeIf { it.length > 8 }
    }

    fun allUrls(text: String?): List<String> {
        if (text.isNullOrBlank()) return emptyList()
        return urlRegex.findAll(text).mapNotNull { m ->
            var url = m.value.trimEnd(*trailing)
            if (url.startsWith("www.", ignoreCase = true)) url = "https://$url"
            url.takeIf { it.length > 8 }
        }.distinct().toList()
    }

    data class MapCoordinates(val lat: Double, val lon: Double, val label: String? = null)

    /**
     * Parses coordinates from OpenStreetMap, Google Maps, Apple Maps and Bing Maps links
     * (the patterns handled by the web app). Returns null for non-map links.
     */
    fun mapCoordinates(url: String?): MapCoordinates? {
        if (url.isNullOrBlank()) return null
        val lower = url.lowercase()
        val isMap = listOf(
            "openstreetmap.org", "osm.org", "google.com/maps", "maps.google.", "maps.apple.com",
            "bing.com/maps", "maps.bing.com",
        ).any { lower.contains(it) }
        if (!isMap) return null
        fun valid(lat: Double?, lon: Double?): MapCoordinates? =
            if (lat != null && lon != null && lat in -90.0..90.0 && lon in -180.0..180.0) {
                MapCoordinates(lat, lon)
            } else null

        // OSM: #map=z/lat/lon
        Regex("""#map=\d+(?:\.\d+)?/(-?\d+(?:\.\d+)?)/(-?\d+(?:\.\d+)?)""").find(url)?.let { m ->
            valid(m.groupValues[1].toDoubleOrNull(), m.groupValues[2].toDoubleOrNull())?.let { return it }
        }
        // OSM/Google query: mlat/mlon, lat/lon, ll, sll, center
        Regex("""(?:[?&#]|^)(?:mlat|lat)=(-?\d+(?:\.\d+)?)""").find(url)?.let { mLat ->
            Regex("""(?:[?&#]|^)(?:mlon|lon)=(-?\d+(?:\.\d+)?)""").find(url)?.let { mLon ->
                valid(mLat.groupValues[1].toDoubleOrNull(), mLon.groupValues[1].toDoubleOrNull())?.let { return it }
            }
        }
        // Apple: ll=lat,lon / sll=lat,lon / center=lat,lon
        Regex("""(?:[?&#]|^)(?:ll|sll|center)=(-?\d+(?:\.\d+)?)(?:,|%2C)(-?\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE)
            .find(url)?.let { m -> valid(m.groupValues[1].toDoubleOrNull(), m.groupValues[2].toDoubleOrNull())?.let { return it } }
        // Google: @lat,lon / !3dlat!4dlon
        Regex("""@(-?\d+(?:\.\d+)?),(-?\d+(?:\.\d+)?)""").find(url)?.let { m ->
            valid(m.groupValues[1].toDoubleOrNull(), m.groupValues[2].toDoubleOrNull())?.let { return it }
        }
        Regex("""!3d(-?\d+(?:\.\d+)?)!4d(-?\d+(?:\.\d+)?)""").find(url)?.let { m ->
            valid(m.groupValues[1].toDoubleOrNull(), m.groupValues[2].toDoubleOrNull())?.let { return it }
        }
        // Google/Bing: q=lat,lon or cp=lat~lon
        Regex("""(?:[?&](?:q|query)=)(-?\d+(?:\.\d+)?)(?:,|%2C|~)(-?\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE)
            .find(url)?.let { m -> valid(m.groupValues[1].toDoubleOrNull(), m.groupValues[2].toDoubleOrNull())?.let { return it } }
        Regex("""[?&]cp=(-?\d+(?:\.\d+)?)~(-?\d+(?:\.\d+)?)""").find(url)?.let { m ->
            valid(m.groupValues[1].toDoubleOrNull(), m.groupValues[2].toDoubleOrNull())?.let { return it }
        }
        return null
    }

    /**
     * Coordinates or address-like plain text that should be resolved via /api/geo/search.
     * Conservative so normal chat text does not trigger unnecessary lookups.
     */
    fun geoCandidate(text: String?): String? {
        val value = text?.trim()?.takeIf { it.isNotBlank() && it.length <= 120 } ?: return null
        Regex("""^(-?\d{1,2}(?:\.\d+)?)\s*,\s*(-?\d{1,3}(?:\.\d+)?)$""").matchEntire(value)?.let { m ->
            val lat = m.groupValues[1].toDoubleOrNull()
            val lon = m.groupValues[2].toDoubleOrNull()
            if (lat != null && lon != null && lat in -90.0..90.0 && lon in -180.0..180.0) return value
        }
        if (Regex("""^\d{5}\s+\p{L}[\p{L}\s.\-]{1,60}$""").matches(value)) return value
        if (Regex("""^\p{L}[\p{L}\s.\-]{1,50}\s+\d+[a-zA-Z]?(?:,\s*\p{L}.*)?$""").matches(value)) return value
        return null
    }

    fun osmUrl(lat: Double, lon: Double, label: String? = null): String =
        "https://www.openstreetmap.org/?mlat=$lat&mlon=$lon#map=16/$lat/$lon"

    fun mapsIntentUri(lat: Double, lon: Double, label: String? = null): String {
        val q = if (label.isNullOrBlank()) "$lat,$lon" else "$lat,$lon(${android.net.Uri.encode(label)})"
        return "geo:$lat,$lon?q=$q"
    }
}
