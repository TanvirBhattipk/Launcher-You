package com.oneuiclone.home.icons

import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.io.StringReader
import javax.xml.parsers.SAXParserFactory

/**
 * Pure-Kotlin model and parser for Android icon pack `appfilter.xml` files (both compiled
 * `res/xml/appfilter.xml` via [XmlPullParser] and plain-text `assets/appfilter.xml` / `res/raw/appfilter.xml`).
 */
data class AppFilter(
    /** Exact normalized component key (`package/fullClassName`) -> drawable resource name. */
    val components: Map<String, String> = emptyMap(),
    /** Package-level fallback (`package`) -> first declared drawable resource name. */
    val packages: Map<String, String> = emptyMap(),
    /** Exact normalized component key -> dynamic calendar drawable prefix (e.g. `calendar_`). */
    val calendars: Map<String, String> = emptyMap(),
    /** Package-level fallback -> dynamic calendar drawable prefix. */
    val calendarPackages: Map<String, String> = emptyMap(),
    /** Drawable name -> dynamic clock layer configuration (`<dynamic-clock>`). */
    val clocks: Map<String, DynamicClock> = emptyMap(),
    /** Background drawables for unthemed app compositing (`<iconback>`). */
    val iconBacks: List<String> = emptyList(),
    /** Mask drawables (`PorterDuff.Mode.DST_OUT`) for unthemed app compositing (`<iconmask>`). */
    val iconMasks: List<String> = emptyList(),
    /** Overlay drawables drawn above unthemed apps (`<iconupon>`). */
    val iconUpons: List<String> = emptyList(),
    /** Scale factor applied to unthemed app icons inside masking (`<scale factor="..."/>`). */
    val scale: Float = 1f,
) {
    /** Metadata for a `<dynamic-clock>` drawable whose layers rotate via `RotateDrawable.setLevel`. */
    data class DynamicClock(
        val hourLayerIndex: Int = -1,
        val minuteLayerIndex: Int = -1,
        val secondLayerIndex: Int = -1,
        val defaultHour: Int = 0,
        val defaultMinute: Int = 0,
        val defaultSecond: Int = 0,
    ) {
        /**
         * RotateDrawable levels (0..9999 for 0°..360°) for `(hour24, minute, second)` relative to
         * the clock artwork's default hand positions.
         */
        fun levels(hour24: Int, minute: Int, second: Int): Triple<Int, Int, Int> {
            val h12 = Math.floorMod(hour24, 12)
            val m = Math.floorMod(minute, 60)
            val s = Math.floorMod(second, 60)
            val defH = Math.floorMod(defaultHour, 12)
            val defM = Math.floorMod(defaultMinute, 60)
            val defS = Math.floorMod(defaultSecond, 60)

            val hourMins = Math.floorMod(h12 * 60 + m - (defH * 60 + defM), 720)
            val hourLevel = (hourMins * 10000 / 720) % 10000
            val minDelta = Math.floorMod(m - defM, 60)
            val minLevel = (minDelta * 10000 / 60) % 10000
            val secDelta = Math.floorMod(s - defS, 60)
            val secLevel = (secDelta * 10000 / 60) % 10000
            return Triple(hourLevel, minLevel, secLevel)
        }
    }

    val isEmpty: Boolean
        get() = components.isEmpty() && packages.isEmpty() && calendars.isEmpty() && calendarPackages.isEmpty() && !hasMasking()

    fun hasMasking(): Boolean = iconBacks.isNotEmpty() || iconMasks.isNotEmpty() || iconUpons.isNotEmpty()

    /**
     * Candidate dynamic calendar drawable names for `(pkg, cls)` on [dayOfMonth] (1..31), ordered
     * from most specific (exact component) to package fallback, trying unpadded then 2-digit zero-padded.
     */
    fun calendarCandidates(pkg: String, cls: String?, dayOfMonth: Int): List<String> {
        val day = dayOfMonth.coerceIn(1, 31)
        val out = ArrayList<String>(4)
        fun addPrefix(prefix: String?) {
            if (prefix.isNullOrEmpty()) return
            val plain = "$prefix$day"
            if (plain !in out) out += plain
            if (day < 10) {
                val padded = "${prefix}0$day"
                if (padded !in out) out += padded
            }
        }
        val key = componentKey(pkg, cls)
        if (key != null) addPrefix(calendars[key])
        addPrefix(calendarPackages[pkg])
        return out
    }

    /** Drawable name for `(pkg, cls)`: exact component match first, then package-level fallback. */
    fun drawableFor(pkg: String, cls: String?): String? {
        val key = componentKey(pkg, cls)
        if (key != null) components[key]?.let { return it }
        return packages[pkg]
    }

    /** Dynamic clock metadata for [drawableName], if any. */
    fun clockFor(drawableName: String): DynamicClock? = clocks[drawableName]

    /** Deterministic choice among `<iconback>` drawables so unthemed icons stay stable across reloads. */
    fun iconBackFor(seed: String): String? = pickStable(iconBacks, seed)

    /** Deterministic choice among `<iconmask>` drawables. */
    fun iconMaskFor(seed: String): String? = pickStable(iconMasks, seed)

    /** Deterministic choice among `<iconupon>` drawables. */
    fun iconUponFor(seed: String): String? = pickStable(iconUpons, seed)

    companion object {
        val EMPTY = AppFilter()

        /**
         * Normalizes a `component` attribute from `appfilter.xml` into `(packageName, fullClassName?)`.
         * Accepts `ComponentInfo{pkg/cls}`, `ComponentInfo{pkg/.Cls}`, `pkg/cls`, `pkg/.Cls`, and
         * package-only entries like `ComponentInfo{pkg}` or `ComponentInfo{pkg/}`.
         */
        fun parseComponent(raw: String?): Pair<String, String?>? {
            if (raw.isNullOrBlank()) return null
            var s = raw.trim()
            if (s.startsWith("ComponentInfo{", ignoreCase = true) && s.endsWith("}")) {
                s = s.substring(s.indexOf('{') + 1, s.length - 1).trim()
            } else if (s.startsWith("ComponentInfo{", ignoreCase = true)) {
                s = s.substring(s.indexOf('{') + 1).trim()
            }
            if (s.isEmpty()) return null
            val slash = s.indexOf('/')
            if (slash < 0) return s to null
            val pkg = s.substring(0, slash).trim()
            if (pkg.isEmpty()) return null
            val rawCls = s.substring(slash + 1).trim()
            if (rawCls.isEmpty()) return pkg to null
            val cls = if (rawCls.startsWith(".")) "$pkg$rawCls" else rawCls
            return pkg to cls
        }

        /** Normalizes `(pkg, cls)` into `"pkg/fullClassName"` (expanding a leading `.`). */
        fun componentKey(pkg: String, cls: String?): String? {
            if (pkg.isBlank() || cls.isNullOrBlank()) return null
            val trimmed = cls.trim()
            val full = if (trimmed.startsWith(".")) "$pkg$trimmed" else trimmed
            return "$pkg/$full"
        }

        /** Stable FNV-1a index in `0 until count` so fallback masking never jitters across reloads. */
        fun stableIndex(seed: String, count: Int): Int {
            if (count <= 1) return 0
            var h = -2128831035
            for (ch in seed) {
                h = (h xor ch.code) * 16777619
            }
            return (h and 0x7FFFFFFF) % count
        }

        private fun pickStable(list: List<String>, seed: String): String? =
            if (list.isEmpty()) null else list[stableIndex(seed, list.size)]
    }
}

/** Accumulates parsed `appfilter.xml` tags from either `XmlPullParser`, `SAXParser`, or regex fallback. */
internal class AppFilterBuilder {
    private val components = LinkedHashMap<String, String>()
    private val packages = LinkedHashMap<String, String>()
    private val calendars = LinkedHashMap<String, String>()
    private val calendarPackages = LinkedHashMap<String, String>()
    private val clocks = LinkedHashMap<String, AppFilter.DynamicClock>()
    private val iconBacks = ArrayList<String>()
    private val iconMasks = ArrayList<String>()
    private val iconUpons = ArrayList<String>()
    private var scale = 1f

    fun onStartTag(
        tag: String,
        attr: (String) -> String?,
        allAttrs: () -> List<Pair<String, String>>,
    ) {
        when (tag.lowercase()) {
            "item" -> {
                val drawable = attr("drawable")?.trim()?.takeIf { it.isNotEmpty() } ?: return
                val (pkg, cls) = AppFilter.parseComponent(attr("component")) ?: return
                if (cls != null) components["$pkg/$cls"] = drawable
                packages.putIfAbsent(pkg, drawable)
            }
            "calendar" -> {
                val prefix = attr("prefix")?.trim()?.takeIf { it.isNotEmpty() } ?: return
                val (pkg, cls) = AppFilter.parseComponent(attr("component")) ?: return
                if (cls != null) calendars["$pkg/$cls"] = prefix
                calendarPackages.putIfAbsent(pkg, prefix)
            }
            "dynamic-clock", "clock" -> {
                val drawable = attr("drawable")?.trim()?.takeIf { it.isNotEmpty() } ?: return
                clocks[drawable] = AppFilter.DynamicClock(
                    hourLayerIndex = attr("hourLayerIndex")?.trim()?.toIntOrNull() ?: -1,
                    minuteLayerIndex = attr("minuteLayerIndex")?.trim()?.toIntOrNull() ?: -1,
                    secondLayerIndex = attr("secondLayerIndex")?.trim()?.toIntOrNull() ?: -1,
                    defaultHour = attr("defaultHour")?.trim()?.toIntOrNull() ?: 0,
                    defaultMinute = attr("defaultMinute")?.trim()?.toIntOrNull() ?: 0,
                    defaultSecond = attr("defaultSecond")?.trim()?.toIntOrNull() ?: 0,
                )
            }
            "iconback" -> collectDrawables(allAttrs(), iconBacks)
            "iconmask" -> collectDrawables(allAttrs(), iconMasks)
            "iconupon" -> collectDrawables(allAttrs(), iconUpons)
            "scale" -> {
                val f = attr("factor")?.trim()?.toFloatOrNull()
                if (f != null && f.isFinite() && f > 0f) {
                    scale = f.coerceIn(0.2f, 2.0f)
                }
            }
        }
    }

    private fun collectDrawables(attrs: List<Pair<String, String>>, dst: MutableList<String>) {
        for ((name, rawVal) in attrs) {
            // Standard icon packs use img1, img2, ... (or img / drawable); ignore unrelated attributes like xmlns.
            val key = name.lowercase()
            if (key.startsWith("xmlns")) continue
            val v = rawVal.trim()
            if (v.isNotEmpty() && v !in dst) dst += v
        }
    }

    fun build() = AppFilter(
        components = components,
        packages = packages,
        calendars = calendars,
        calendarPackages = calendarPackages,
        clocks = clocks,
        iconBacks = iconBacks,
        iconMasks = iconMasks,
        iconUpons = iconUpons,
        scale = scale,
    )
}

/** Parses `appfilter.xml` from compiled Android XML resources or plain-text XML streams. */
object AppFilterParser {

    /** Parses a compiled Android `res/xml/appfilter.xml` (or any [XmlPullParser]). */
    fun parsePullParser(parser: XmlPullParser): AppFilter {
        val builder = AppFilterBuilder()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                val tag = parser.name ?: ""
                builder.onStartTag(
                    tag = tag,
                    attr = { wanted ->
                        var found: String? = null
                        for (i in 0 until parser.attributeCount) {
                            if (parser.getAttributeName(i).equals(wanted, ignoreCase = true)) {
                                found = parser.getAttributeValue(i)
                                break
                            }
                        }
                        found
                    },
                    allAttrs = {
                        val list = ArrayList<Pair<String, String>>(parser.attributeCount)
                        for (i in 0 until parser.attributeCount) {
                            list += (parser.getAttributeName(i) ?: "") to (parser.getAttributeValue(i) ?: "")
                        }
                        list
                    },
                )
            }
            event = parser.next()
        }
        return builder.build()
    }

    /** Parses a plain-text `assets/appfilter.xml` or `res/raw/appfilter.xml` stream. */
    fun parseXml(input: InputStream): AppFilter {
        val bytes = input.readBytes()
        if (bytes.isEmpty()) return AppFilter.EMPTY
        return try {
            parseWithSax(bytes)
        } catch (_: Exception) {
            // Many real-world icon packs ship slightly malformed assets/appfilter.xml (unescaped &, stray chars).
            parseLenient(String(bytes, Charsets.UTF_8))
        }
    }

    /** Convenience overload for unit tests and in-memory XML strings. */
    fun parseXml(xml: String): AppFilter = parseXml(ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)))

    private fun parseWithSax(bytes: ByteArray): AppFilter {
        val builder = AppFilterBuilder()
        val factory = SAXParserFactory.newInstance().apply {
            isNamespaceAware = false
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        }
        val text = stripBom(String(bytes, Charsets.UTF_8))
        factory.newSAXParser().parse(InputSource(StringReader(text)), object : DefaultHandler() {
            override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes?) {
                val tag = qName?.takeIf { it.isNotEmpty() } ?: localName ?: return
                val a = attributes ?: return
                builder.onStartTag(
                    tag = tag,
                    attr = { wanted ->
                        var found: String? = null
                        for (i in 0 until a.length) {
                            if (a.getQName(i).equals(wanted, ignoreCase = true) ||
                                a.getLocalName(i).equals(wanted, ignoreCase = true)
                            ) {
                                found = a.getValue(i)
                                break
                            }
                        }
                        found
                    },
                    allAttrs = {
                        val list = ArrayList<Pair<String, String>>(a.length)
                        for (i in 0 until a.length) {
                            list += (a.getQName(i).ifEmpty { a.getLocalName(i) }) to (a.getValue(i) ?: "")
                        }
                        list
                    },
                )
            }
        })
        return builder.build()
    }

    private val COMMENT_RE = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
    private val TAG_RE = Regex("<([a-zA-Z][a-zA-Z0-9_-]*)\\b([^>]*)/?>")
    private val ATTR_RE = Regex("""([a-zA-Z_:][a-zA-Z0-9_.:-]*)\s*=\s*(?:"([^"]*)"|'([^']*)')""")

    /** Lenient scanner for third-party `assets/appfilter.xml` files that fail strict XML parsing. */
    internal fun parseLenient(rawXml: String): AppFilter {
        val builder = AppFilterBuilder()
        val clean = COMMENT_RE.replace(stripBom(rawXml), "")
        for (m in TAG_RE.findAll(clean)) {
            val tag = m.groupValues[1]
            val body = m.groupValues[2]
            if (body.isBlank()) continue
            val attrs = ArrayList<Pair<String, String>>()
            for (am in ATTR_RE.findAll(body)) {
                val name = am.groupValues[1]
                val value = decodeEntities(am.groupValues[2].ifEmpty { am.groupValues[3] })
                attrs += name to value
            }
            builder.onStartTag(
                tag = tag,
                attr = { wanted -> attrs.firstOrNull { it.first.equals(wanted, ignoreCase = true) }?.second },
                allAttrs = { attrs },
            )
        }
        return builder.build()
    }

    private fun stripBom(s: String): String = if (s.isNotEmpty() && s[0] == '\uFEFF') s.substring(1) else s

    private fun decodeEntities(s: String): String =
        if ('&' !in s) s
        else s.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'")
}
