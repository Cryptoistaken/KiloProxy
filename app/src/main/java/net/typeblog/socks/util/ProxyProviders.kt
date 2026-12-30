package net.typeblog.socks.util

/**
 * Provider identification for country-aware proxy services.
 *
 * A profile is attributed to a known provider when its host matches the
 * provider's gateway domain OR its username carries the provider's country
 * marker (host takes priority). Unknown providers fall back to a generic
 * detection: a username whose last segment is a 2-letter ISO country code
 * preceded by `-` or `_` (e.g. `user-US`, `acct_de`).
 *
 *   OwlProxy   host *.owlproxy.com            username ..._custom_zone_<cc>
 *   RapidProxy host *.rapidproxy.io           username ...-residential-<cc>
 *   ClipProxy  host *.cliproxy.io             username ...-region-<cc>
 *   IpDeep     host *.ipdeep.com              username ...-res-country-<cc>[-state-<city>]-session-<id>-sessiontime-<t>]
 *              (the -state-<city> segment is optional; sticky = -session- block present)
 *   ProxyRise  host *.proxyrise.com            username res-<cc> (e.g. res-aq)
 *              (country zone is exactly res-<cc>; base is always "res")
 *   ProxyGw    any                             username <name>-<cc>[-r|-s]
 *              (no suffix or r = rotating; s = sticky; country is the token before optional mode)
 *   SX.ORG     any                             username <acct>-pool-res-country-<cc>-mode-<query|hold>-tier-premium[-session-<hex>]
 *   Generic    any                           username ...[-_]<cc>
  */
object ProxyProviders {
    const val TYPE_CUSTOM = "custom"
    const val TYPE_OWL = "owl"
    const val TYPE_RAPID = "rapid"
    const val TYPE_CLIP = "clip"
    const val TYPE_IPDEEP = "ipdeep"
    const val TYPE_PROXYRISE = "proxyrise"
    const val TYPE_PROXYGW = "proxygw"
    const val TYPE_SX = "sx"
    const val TYPE_GENERIC = "generic"

    data class GenericParts(
        val base: String,
        val separator: String,
        val upper: Boolean,
        val country: String
    )

    data class ProxyGwParts(
        val base: String,
        val country: String,
        val mode: String
    )

    data class SxParts(
        val account: String,
        val country: String,
        val mode: String,
        val tier: String,
        val session: String?
    )

    fun detectType(host: String, username: String): String = when {
        isOwl(host, username) -> TYPE_OWL
        isRapid(host, username) -> TYPE_RAPID
        isClip(host, username) -> TYPE_CLIP
        isSx(host, username) -> TYPE_SX
        isIpDeep(host, username) -> TYPE_IPDEEP
        isProxyRise(host, username) -> TYPE_PROXYRISE
        proxyGwParts(username) != null -> TYPE_PROXYGW
        genericParts(username) != null -> TYPE_GENERIC
        else -> TYPE_CUSTOM
    }

    fun isOwl(host: String, username: String): Boolean =
        hostEndsWith(host, "owlproxy.com") || username.contains("_custom_zone_")

    fun isRapid(host: String, username: String): Boolean =
        hostEndsWith(host, "rapidproxy.io") ||
            Regex("^(.+)-residential-[a-zA-Z]{2}(.*)$").matches(username)

    fun isClip(host: String, username: String): Boolean =
        hostEndsWith(host, "cliproxy.io") ||
            Regex("^(.+)-region-[a-zA-Z]{2}(.*)$").matches(username)

    fun isIpDeep(host: String, username: String): Boolean =
        hostEndsWith(host, "ipdeep.com") ||
            Regex("^(.+)-res-country-[a-zA-Z]{2}(.*)$").matches(username)

    fun isProxyRise(host: String, username: String): Boolean =
        hostEndsWith(host, "proxyrise.com") ||
            Regex("^res-[a-zA-Z]{2}$").matches(username.trim())

    fun isSx(host: String, username: String): Boolean = sxParts(username) != null

    /**
     * Splits an SX.ORG residential login, e.g.
     * `acct-pool-res-country-US-mode-query-tier-premium` or with a trailing
     * `-session-<hex>` for sticky/hold lines. The country is the only piece
     * that changes when switching countries; mode/tier/session stay intact.
     */
    fun sxParts(username: String): SxParts? {
        val m = Regex("^([a-z0-9]+)-pool-res-country-([A-Za-z]{2})-mode-(query|hold)-tier-([a-z]+)(?:-session-([0-9a-f]+))?$")
            .find(username.trim()) ?: return null
        val cc = m.groupValues[2].uppercase()
        if (Countries.ALL.none { it.code == cc }) return null
        return SxParts(
            m.groupValues[1],
            cc,
            m.groupValues[3],
            m.groupValues[4],
            m.groupValues.getOrNull(5)?.takeIf { it.isNotEmpty() }
        )
    }

    /**
     * Splits a ProxyGw username, e.g. `rabbi-us` (default rotating),
     * `rabbi-us-r` (explicit rotating) or `scraper-bd-s` (sticky).
     * Keeps the mode separate from the base so country switches can rewrite
     * only the country token. Missing suffix means rotating (`r`).
     */
    fun proxyGwParts(username: String): ProxyGwParts? {
        val m = Regex("^([a-z0-9_]{1,32})-([A-Za-z]{2})(?:-([rs]))?$").find(username.trim()) ?: return null
        val cc = m.groupValues[2].uppercase()
        if (Countries.ALL.none { it.code == cc }) return null
        val mode = m.groupValues.getOrNull(3)?.lowercase()?.takeIf { it.isNotEmpty() } ?: "r"
        return ProxyGwParts(m.groupValues[1], cc, mode)
    }

    fun label(type: String): String = when (type) {
        TYPE_OWL -> "OwlProxy"
        TYPE_RAPID -> "RapidProxy"
        TYPE_CLIP -> "ClipProxy"
        TYPE_IPDEEP -> "IpDeep"
        TYPE_PROXYRISE -> "Proxyrise"
        TYPE_PROXYGW -> "ProxyGw"
        TYPE_SX -> "SX"
        TYPE_GENERIC -> "Custom"
        else -> "Custom"
    }

    /**
     * Splits a generic country-code username, e.g. `user-US` or `acct_de`.
     * Requires the trailing 2-letter token to be a real ISO country code.
     */
    fun genericParts(username: String): GenericParts? {
        val m = Regex("^(.+)([-_])([A-Za-z]{2})$").find(username) ?: return null
        val token = m.groupValues[3]
        val cc = token.uppercase()
        if (Countries.ALL.none { it.code == cc }) return null
        return GenericParts(m.groupValues[1], m.groupValues[2], token.all { it.isUpperCase() }, cc)
    }

    fun parseCountry(username: String, type: String): String? = when (type) {
        TYPE_OWL -> Regex("^(.+?)_custom_zone_([a-zA-Z]{2})(.*)$").find(username)?.groupValues?.get(2)
        TYPE_RAPID -> Regex("^(.+)-residential-([a-zA-Z]{2})(.*)$").find(username)?.groupValues?.get(2)
        TYPE_CLIP -> Regex("^(.+)-region-([a-zA-Z]{2})(.*)$").find(username)?.groupValues?.get(2)
        TYPE_IPDEEP -> Regex("^(.+)-res-country-([a-zA-Z]{2})(.*)$").find(username)?.groupValues?.get(2)
        TYPE_PROXYRISE -> Regex("^res-([a-zA-Z]{2})$").find(username.trim())?.groupValues?.get(1)
        TYPE_PROXYGW -> proxyGwParts(username)?.country
        TYPE_SX -> sxParts(username)?.country
        TYPE_GENERIC -> genericParts(username)?.country
        else -> null
    }

    /**
     * Display country code (uppercased) for a server+username pair, or null.
     * Same derivation everywhere so cards, sheets, and screens agree.
     */
    fun displayCountry(host: String, username: String): String? {
        val type = detectType(host, username)
        return parseCountry(username, type)?.uppercase()
    }

    fun extractBase(username: String, type: String): String? = when (type) {
        TYPE_OWL -> Regex("^(.+?)_custom_zone_[a-zA-Z]{2}(.*)$").find(username)?.groupValues?.get(1)
        TYPE_RAPID -> Regex("^(.+)-residential-[a-zA-Z]{2}(.*)$").find(username)?.groupValues?.get(1)
        TYPE_CLIP -> Regex("^(.+)-region-[a-zA-Z]{2}(.*)$").find(username)?.groupValues?.get(1)
        TYPE_IPDEEP -> Regex("^(.+)-res-country-[a-zA-Z]{2}(.*)$").find(username)?.groupValues?.get(1)
        TYPE_PROXYRISE -> "res"
        TYPE_PROXYGW -> proxyGwParts(username)?.base
        TYPE_SX -> sxParts(username)?.account
        TYPE_GENERIC -> genericParts(username)?.base
        else -> null
    }

    /**
     * Rewrites an IpDeep username to a new country, preserving any trailing
     * block (`-state-<city>-session-<id>-sessiontime-<t>` or the stateless
     * `-session-<id>-sessiontime-<t>`) untouched.
     */
    fun switchIpDeepCountry(username: String, countryCode: String): String? {
        val m = Regex("^(.+)-res-country-[a-zA-Z]{2}(.*)$").find(username) ?: return null
        return "${m.groupValues[1]}-res-country-${countryCode.lowercase()}${m.groupValues[2]}"
    }

    /**
     * Rewrites a ProxyGw username's mode suffix (`-r` rotating / `-s` sticky)
     * while keeping base name and country.
     */
    fun switchProxyGwMode(username: String, mode: String): String? {
        val parts = proxyGwParts(username) ?: return null
        val suffix = if (mode.equals("s", true) || mode.equals("sticky", true)) "-s" else ""
        return "${parts.base}-${parts.country.lowercase()}$suffix"
    }

    /** IpDeep sticky session = a `-session-<id>` block is present. */
    fun isIpDeepSticky(username: String): Boolean =
        Regex("-session-\\d+").containsMatchIn(username)

    /** Session id from an IpDeep sticky username, if present. */
    fun ipdeepSessionId(username: String): String? =
        Regex("-session-(\\d+)").find(username)?.groupValues?.get(1)

    /** Stick time (minutes) from an IpDeep sticky username, if present. */
    fun parseIpDeepTime(username: String): Int? =
        Regex("-sessiontime-(\\d+)").find(username)?.groupValues?.get(1)?.toIntOrNull()

    /**
     * Builds an IpDeep username. Sticky keeps (or mints) a numeric session id
     * and appends `-session-<id>-sessiontime-<t>`; unique strips the block.
     */
    fun buildIpDeep(
        base: String,
        countryCode: String,
        mode: String,
        time: Int,
        sessionId: String?
    ): String {
        val zone = "$base-res-country-${countryCode.lowercase()}"
        if (mode != "sticky") return zone
        val sid = sessionId ?: (1000000000L..9999999999L).random().toString()
        return "$zone-session-$sid-sessiontime-$time"
    }

    /**
     * Rebuilds a username for the given country. Known providers embed the
     * country in a fixed format (Owl lower case, Rapid/Clip upper case). For
     * generic profiles the original separator and casing are preserved.
     */
    fun buildUsername(
        base: String,
        type: String,
        countryCode: String,
        mode: String = "unique",
        time: Int = 5,
        separator: String = "-",
        upper: Boolean = true
    ): String? = when (type) {
        TYPE_OWL -> {
            val zone = "_custom_zone_${countryCode.lowercase()}"
            if (mode == "sticky") {
                val sid = (10000000..99999999).random()
                "${base}${zone}_st__city_sid_${sid}_time_${time}"
            } else {
                "${base}${zone}"
            }
        }
        TYPE_RAPID -> "${base}-residential-${countryCode.uppercase()}"
        TYPE_CLIP -> "${base}-region-${countryCode.uppercase()}"
        TYPE_IPDEEP -> "${base}-res-country-${countryCode.lowercase()}"
        TYPE_PROXYRISE -> "res-${countryCode.lowercase()}"
        TYPE_PROXYGW -> if (countryCode.length == 2) "$base-${countryCode.lowercase()}" else null
        TYPE_GENERIC -> "$base$separator${if (upper) countryCode.uppercase() else countryCode.lowercase()}"
        else -> null
    }

    private fun hostEndsWith(host: String, domain: String): Boolean {
        val h = host.trim().lowercase()
        return h == domain || h.endsWith(".$domain")
    }

    /**
     * Display name derived from a hostname: the second-level domain label
     * with the first letter capitalized. `gw.proxyrise.com` -> "Proxyrise",
     * `proxy.example.com` -> "Example". Returns null for IPs, single
     * labels, and blanks so callers can fall back to a fixed label.
     */
    fun nameFromHost(host: String): String? {
        val h = host.trim().lowercase()
        if (h.isEmpty() || h.matches(Regex("^[0-9.]+$")) || h.matches(Regex("^\\[[0-9a-fA-F:]+\\]$"))) return null
        val parts = h.split(".").filter { it.isNotEmpty() }
        if (parts.size < 2) return null
        val sld = parts[parts.size - 2].replace(Regex("[^a-z0-9]"), "")
        if (sld.isEmpty()) return null
        return sld.replaceFirstChar { it.uppercase() }
    }

    /**
     * Rewrite a username to a new provider country zone, or null when the
     * profile type does not support country switching. Pure string logic;
     * callers persist the result and restart the VPN themselves.
     */
    fun switchCountry(host: String, username: String, countryCode: String): String? {
        return when (val type = detectType(host, username)) {
            TYPE_OWL -> {
                // Preserve sticky suffix if present; rebuild only the country zone.
                val match = Regex("^(.+?)_custom_zone_[a-zA-Z]{2}(_st__city_sid_\\d+_time_\\d+)?$")
                    .find(username) ?: return null
                val base = match.groupValues[1]
                "${base}_custom_zone_${countryCode.lowercase()}${match.groupValues[2]}"
            }
            TYPE_RAPID, TYPE_CLIP -> {
                val base = extractBase(username, type) ?: return null
                buildUsername(base, type, countryCode)
            }
            TYPE_IPDEEP -> switchIpDeepCountry(username, countryCode)
            TYPE_PROXYRISE -> if (Regex("^res-[a-zA-Z]{2}$").matches(username.trim())) {
                buildUsername("res", type, countryCode)
            } else {
                null
            }
            TYPE_PROXYGW -> {
                val parts = proxyGwParts(username) ?: return null
                val suffix = if (parts.mode == "s") "-s" else ""
                "${parts.base}-${countryCode.lowercase()}$suffix"
            }
            TYPE_SX -> {
                val parts = sxParts(username) ?: return null
                val session = if (parts.session != null) "-session-${parts.session}" else ""
                "${parts.account}-pool-res-country-${countryCode.uppercase()}-mode-${parts.mode}-tier-${parts.tier}$session"
            }
            TYPE_GENERIC -> {
                val parts = genericParts(username) ?: return null
                buildUsername(
                    parts.base, type, countryCode,
                    separator = parts.separator, upper = parts.upper
                )
            }
            else -> null
        }
    }
}
