package com.oneuiclone.home.icons

import org.xmlpull.v1.XmlPullParser
import java.io.InputStream

/** Parsed contents of an icon pack's `appfilter.xml`. */
class AppFilter internal constructor(
    private val exact: Map<String, String>,
    private val packageOnly: Map<String, String>,
    private val packageFirst: Map<String, String>,
    private val calendarExact: Map<String, String>,
    private val calendarPackage: Map<String, String>,
    private val clocks: Map<String, DynamicClock>,
    val iconBacks: List<String>,
    val iconMasks: List<String>,
    val iconUpons: List<String>,
    val scale: Float,
) {
    /** Layer indices of a clock icon's hands, and the time the artwork shows at level 0. */
    data class DynamicClock(
        val hourLayerIndex: Int,
        val minuteLayerIndex: Int,
        val secondLayerIndex: Int,
        val defaultHour: Int,
        val defaultMinute: Int,
        val defaultSecond: Int,
    ) {
        /** Rotation levels (0..9999) for the hour, minute and second hands. */
        fun levels(hour24: Int, minute: Int, second: Int): Triple<Int, Int, Int> {
            val now = (hour24 % 12) * 60 + minute
            val base = (defaultHour % 12) * 60 + defaultMinute
            return Triple(
                Math.floorMod(now - base, 720) * 10000 / 720,
                Math.floorMod(minute - defaultMinute, 60) * 10000 / 60,
                Math.floorMod(second - defaultSecond, 60) * 10000 / 60,
            )
        }
    }

    val isEmpty: Boolean
        get() = exact.isEmpty() && packageOnly.isEmpty() && calendarExact.isEmpty() &&
            calendarPackage.isEmpty() && clocks.isEmpty() && !hasMasking()

    fun drawableFor(pkg: String, cls: String?): String? =
        cls?.let { exact[key(pkg, it)] } ?: packageOnly[pkg] ?: packageFirst[pkg]

    /** Drawable names to try for a calendar icon on [day], best first. */
    fun calendarCandidates(pkg: String, cls: String?, day: Int): List<String> {
        val prefix = cls?.let { calendarExact[key(pkg, it)] } ?: calendarPackage[pkg]
            ?: return emptyList()
        return if (day < 10) listOf("$prefix$day", "${prefix}0$day") else listOf("$prefix$day")
    }

    fun clockFor(drawableName: String): DynamicClock? = clocks[drawableName]

    fun hasMasking(): Boolean =
        iconBacks.isNotEmpty() || iconMasks.isNotEmpty() || iconUpons.isNotEmpty()

    fun iconBackFor(seed: String): String? = pick(iconBacks, seed)

    fun iconMaskFor(seed: String): String? = pick(iconMasks, seed)

    fun iconUponFor(seed: String): String? = pick(iconUpons, seed)

    private fun pick(list: List<String>, seed: String): String? =
        if (list.isEmpty()) null else list[Math.floorMod(seed.hashCode(), list.size)]

    companion object {
        val EMPTY: AppFilter = AppFilterParser.Builder().build()

        internal fun key(pkg: String, cls: String): String =
            pkg + "/" + if (cls.startsWith(".")) pkg + cls else cls
    }
}

/** Reads `appfilter.xml`, either compiled (pull parser) or plain text. */
object AppFilterParser {

    private val COMMENT = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
    private val TAG = Regex("<([A-Za-z][\\w-]*)((?:\\s+[\\w:-]+\\s*=\\s*(?:\"[^\"]*\"|'[^']*'))*)\\s*/?>")
    private val ATTR = Regex("([\\w:-]+)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')")

    fun parsePullParser(parser: XmlPullParser): AppFilter {
        val builder = Builder()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                val attrs = LinkedHashMap<String, String>()
                for (i in 0 until parser.attributeCount) {
                    attrs[parser.getAttributeName(i)] = parser.getAttributeValue(i)
                }
                builder.add(parser.name, attrs)
            }
            event = parser.next()
        }
        return builder.build()
    }

    fun parseXml(stream: InputStream): AppFilter =
        parseXml(stream.readBytes().toString(Charsets.UTF_8))

    /** Tag scanner rather than a strict XML parser: many packs ship malformed files. */
    fun parseXml(xml: String): AppFilter {
        val builder = Builder()
        for (tag in TAG.findAll(COMMENT.replace(xml, ""))) {
            val attrs = LinkedHashMap<String, String>()
            for (a in ATTR.findAll(tag.groupValues[2])) {
                attrs[a.groupValues[1]] = unescape(a.groupValues[2].ifEmpty { a.groupValues[3] })
            }
            builder.add(tag.groupValues[1], attrs)
        }
        return builder.build()
    }

    private fun unescape(value: String): String =
        value.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
            .replace("&apos;", "'").replace("&amp;", "&")

    internal class Builder {
        private val exact = HashMap<String, String>()
        private val packageOnly = HashMap<String, String>()
        private val packageFirst = HashMap<String, String>()
        private val calendarExact = HashMap<String, String>()
        private val calendarPackage = HashMap<String, String>()
        private val clocks = HashMap<String, AppFilter.DynamicClock>()
        private val backs = ArrayList<String>()
        private val masks = ArrayList<String>()
        private val upons = ArrayList<String>()
        private var scale = 1f

        fun add(tag: String, attrs: Map<String, String>) {
            when (tag) {
                "item" -> {
                    val (pkg, cls) = component(attrs["component"]) ?: return
                    val drawable = attrs["drawable"]?.takeIf { it.isNotBlank() } ?: return
                    if (cls == null) {
                        packageOnly.putIfAbsent(pkg, drawable)
                    } else {
                        exact.putIfAbsent(AppFilter.key(pkg, cls), drawable)
                        packageFirst.putIfAbsent(pkg, drawable)
                    }
                }
                "calendar" -> {
                    val (pkg, cls) = component(attrs["component"]) ?: return
                    val prefix = attrs["prefix"]?.takeIf { it.isNotBlank() } ?: return
                    if (cls != null) calendarExact.putIfAbsent(AppFilter.key(pkg, cls), prefix)
                    calendarPackage.putIfAbsent(pkg, prefix)
                }
                "dynamic-clock" -> {
                    val drawable = attrs["drawable"] ?: return
                    fun int(name: String, fallback: Int) = attrs[name]?.toIntOrNull() ?: fallback
                    clocks[drawable] = AppFilter.DynamicClock(
                        int("hourLayerIndex", -1),
                        int("minuteLayerIndex", -1),
                        int("secondLayerIndex", -1),
                        int("defaultHour", 0),
                        int("defaultMinute", 0),
                        int("defaultSecond", 0),
                    )
                }
                "iconback" -> images(attrs, backs)
                "iconmask" -> images(attrs, masks)
                "iconupon" -> images(attrs, upons)
                "scale" -> attrs["factor"]?.toFloatOrNull()
                    ?.takeIf { it > 0f }
                    ?.let { scale = it.coerceIn(0.1f, 2f) }
            }
        }

        private fun images(attrs: Map<String, String>, into: MutableList<String>) {
            for ((name, value) in attrs) {
                if (name.startsWith("img") && value.isNotBlank()) into.add(value)
            }
        }

        /** Splits `ComponentInfo{pkg/cls}`; the class is null for package-only entries. */
        private fun component(raw: String?): Pair<String, String?>? {
            val body = raw?.substringAfter('{')?.substringBeforeLast('}')?.trim() ?: return null
            val pkg = body.substringBefore('/').trim()
            if (pkg.isEmpty()) return null
            return pkg to body.substringAfter('/', "").trim().ifEmpty { null }
        }

        fun build() = AppFilter(
            exact, packageOnly, packageFirst, calendarExact, calendarPackage, clocks,
            backs, masks, upons, scale,
        )
    }
}
