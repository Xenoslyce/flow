package io.github.aedev.flow.data.lyrics.karaoke

import io.github.aedev.flow.data.lyrics.WordTimestamp
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.StringReader
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.parsers.ParserConfigurationException
import kotlin.math.roundToLong

/**
 * Parses word-timed LRC and TTML into karaoke lines without using Android or Compose APIs.
 * Unparseable input yields no lines rather than throwing.
 */
object KaraokeLyricsParser {
    private val WORD_DATA_LINE = Regex("^<(.+)>$")
    private val WORD_DATA_ENTRY = Regex("^(.*):(-?\\d+(?:\\.\\d+)?):(-?\\d+(?:\\.\\d+)?)$")
    private val AGENT_TAG = Regex("\\{agent:([^}]+)\\}")
    private val BACKGROUND_TAG = Regex("\\{bg\\}")
    private val ROLES_TO_SKIP = setOf("x-bg", "x-translation", "x-roman")

    fun parse(source: String): List<KaraokeLine> {
        val trimmed = source.trim()
        return when {
            trimmed.isEmpty() -> emptyList()
            trimmed.startsWith("<?xml") || trimmed.startsWith("<tt", ignoreCase = true) -> parseTtml(trimmed)
            else -> parseLrc(trimmed)
        }
    }

    /**
     * Enhanced LRC: `[mm:ss.mmm]` line stamps with `<mm:ss.mmm>` word stamps, or a Metrolist word
     * data line `<word:start:end|...>` in seconds after the line. A trailing stamp closes the line.
     */
    fun parseLrc(lrc: String): List<KaraokeLine> {
        val source = lrc.trim().removeSurrounding("\"", "\"").replace("\\n", "\n")
        val offsetMs =
            LRC_OFFSET_TAG
                .find(source)
                ?.groupValues
                ?.get(1)
                ?.toLongOrNull() ?: 0L
        val lines =
            source
                .lines()
                .map(String::trim)
                .filter { it.isNotBlank() && !it.startsWith("[offset:", ignoreCase = true) }
        val result = mutableListOf<KaraokeLine>()

        var index = 0
        while (index < lines.size) {
            val line = lines[index]
            val stamps = LRC_TIME_TAG.findAll(line).toList()
            val inlineMark = LRC_WORD_TAG.find(line)
            if (stamps.isEmpty() && inlineMark == null) {
                index++
                continue
            }

            val startMs = lrcTime(stamps.firstOrNull()?.groupValues ?: inlineMark!!.groupValues) + offsetMs
            val lineEndMs =
                stamps
                    .lastOrNull()
                    ?.groupValues
                    ?.let(::lrcTime)
                    ?.plus(offsetMs)
                    ?.takeIf { it > startMs }
            val content = if (stamps.isEmpty()) line else LRC_TIME_TAG.replace(line, "").trim()
            val marked = stripLrcTags(content)
            val agent = AGENT_TAG.find(marked)?.groupValues?.get(1)
            val withoutAgent = AGENT_TAG.replace(marked, "").trim()
            val isBackground = BACKGROUND_TAG.containsMatchIn(withoutAgent)
            val text = BACKGROUND_TAG.replace(withoutAgent, "").trim()
            if (text.isEmpty()) {
                index++
                continue
            }

            val dataWords = lines.getOrNull(index + 1)?.let(::wordDataContent)?.let { parseWordData(it, offsetMs) }
            if (dataWords != null) index++
            val words = dataWords ?: parseInlineWords(content, startMs, lineEndMs, offsetMs)

            result +=
                KaraokeLine(
                    startMs = startMs,
                    text = text,
                    words = words,
                    endMs = lineEndMs ?: words.lastOrNull()?.endTime,
                    isBackground = isBackground,
                    agent = agent,
                )
            index++
        }
        return result.sortedBy { it.startMs }
    }

    /** TTML paragraphs, their `<span>` word timings, background lines, translations and romanizations. */
    fun parseTtml(ttml: String): List<KaraokeLine> {
        if (ttml.isBlank()) return emptyList()
        return try {
            val factory =
                DocumentBuilderFactory.newInstance().apply {
                    isNamespaceAware = true
                    isExpandEntityReferences = false
                    trySetFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
                    trySetFeature("http://xml.org/sax/features/external-general-entities", false)
                    trySetFeature("http://xml.org/sax/features/external-parameter-entities", false)
                    trySetFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
                }
            val document = factory.newDocumentBuilder().parse(InputSource(StringReader(ttml)))
            val root = document.documentElement ?: return emptyList()
            val offsetMs = readOffset(root)
            val result = mutableListOf<KaraokeLine>()
            walkDom(findChild(root, "body") ?: root, result, offsetMs, null)
            result.sortedBy { it.startMs }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun wordDataContent(line: String): String? =
        WORD_DATA_LINE
            .matchEntire(line)
            ?.groupValues
            ?.get(1)
            ?.takeIf { !LRC_WORD_TAG.containsMatchIn(line) }

    private fun parseWordData(
        data: String,
        offsetMs: Long,
    ): List<WordTimestamp>? {
        val fragments =
            data.split('|').mapNotNull { part ->
                val match = WORD_DATA_ENTRY.matchEntire(part.trim()) ?: return@mapNotNull null
                val text = match.groupValues[1].trim()
                val start = secondsToMillis(match.groupValues[2])?.plus(offsetMs) ?: return@mapNotNull null
                val end = secondsToMillis(match.groupValues[3])?.plus(offsetMs) ?: return@mapNotNull null
                text.takeIf { it.isNotEmpty() }?.let { TimedText(it, start, end) }
            }
        return inferWordSpans(fragments).takeIf { it.isNotEmpty() }
    }

    private fun parseInlineWords(
        content: String,
        lineStartMs: Long,
        lineEndMs: Long?,
        offsetMs: Long,
    ): List<WordTimestamp> {
        val marks = LRC_WORD_TAG.findAll(content).toList()
        if (marks.isEmpty()) return emptyList()

        val fragments = mutableListOf<TimedText>()
        val prefix = content.substring(0, marks.first().range.first).trim()
        if (prefix.isNotEmpty()) fragments += TimedText(prefix, lineStartMs)
        marks.forEachIndexed { index, mark ->
            val startMs = lrcTime(mark.groupValues) + offsetMs
            val from = mark.range.last + 1
            val to = marks.getOrNull(index + 1)?.range?.first ?: content.length
            val nextMark = marks.getOrNull(index + 1)
            val endMs = nextMark?.let { lrcTime(it.groupValues) + offsetMs } ?: lineEndMs
            fragments += distributeWords(content.substring(from, to), startMs, endMs)
        }
        return inferWordSpans(fragments, lineEndMs)
    }

    private fun DocumentBuilderFactory.trySetFeature(
        name: String,
        value: Boolean,
    ) {
        try {
            setFeature(name, value)
        } catch (_: ParserConfigurationException) {
        }
    }

    private fun readOffset(root: Element): Long {
        val metadata = findChild(root, "metadata") ?: findChild(findChild(root, "head"), "metadata")
        val audio = metadata?.let { findChild(it, "audio") }
        return audio?.let { it.metaAttr("lyricOffset").toDoubleOrNull() }?.let { (it * 1000).roundToLong() } ?: 0L
    }

    private fun walkDom(
        element: Element,
        result: MutableList<KaraokeLine>,
        offsetMs: Long,
        parentAgent: String?,
    ) {
        when {
            element.isNamed("p") -> {
                parseParagraph(element, result, offsetMs, parentAgent)
            }

            else -> {
                val agent = if (element.isNamed("div")) element.metaAttr("agent").ifBlank { parentAgent } else parentAgent
                childElements(element).forEach { walkDom(it, result, offsetMs, agent) }
            }
        }
    }

    private fun parseParagraph(
        paragraph: Element,
        result: MutableList<KaraokeLine>,
        offsetMs: Long,
        parentAgent: String?,
        forcedBackground: Boolean = false,
    ) {
        val begin = paragraph.timingAttr("begin").let(::ttmlTime) ?: firstSpanBegin(paragraph) ?: return
        val startMs = begin + offsetMs
        val endMs = paragraph.timingAttr("end").let(::ttmlTime)?.plus(offsetMs)
        val agent = paragraph.metaAttr("agent").ifBlank { parentAgent }
        val isBackground = forcedBackground || paragraph.metaAttr("role") == "x-bg"
        val syllables = mutableListOf<TimedText>()
        val translations = mutableListOf<String>()
        val romanizations = mutableListOf<String>()
        val backgrounds = mutableListOf<KaraokeLine>()
        val untimed = StringBuilder()

        childNodes(paragraph).forEach { child ->
            when {
                child !is Element -> {
                    collectSpans(child, offsetMs, syllables, untimed)
                }

                child.metaAttr("role") == "x-translation" -> {
                    child.textContent
                        .trim()
                        .takeIf { it.isNotBlank() }
                        ?.let { translations += it }
                }

                child.metaAttr("role") == "x-roman" -> {
                    child.textContent
                        .trim()
                        .takeIf { it.isNotBlank() }
                        ?.let { romanizations += it }
                }

                child.metaAttr("role") == "x-bg" -> {
                    parseParagraph(child, backgrounds, offsetMs, agent, forcedBackground = true)
                }

                else -> {
                    collectSpans(child, offsetMs, syllables, untimed)
                }
            }
        }

        val words = inferWordSpans(mergeSyllables(syllables), endMs)
        val text =
            words
                .takeIf { it.isNotEmpty() }
                ?.let(::joinWordText)
                ?: untimed.toString().trim().ifBlank { paragraph.textContent.trim() }
        if (text.isNotBlank()) {
            result +=
                KaraokeLine(
                    startMs = startMs,
                    text = text,
                    words = words,
                    endMs = endMs ?: words.lastOrNull()?.endTime,
                    isBackground = isBackground,
                    agent = agent,
                    translation = translations.joinToString("\n").ifBlank { null },
                    romanization = romanizations.joinToString("\n").ifBlank { null },
                )
        }
        result += backgrounds
    }

    private fun collectSpans(
        node: Node,
        offsetMs: Long,
        syllables: MutableList<TimedText>,
        untimed: StringBuilder,
    ) {
        if (node.nodeType == Node.TEXT_NODE) {
            untimed.append(node.textContent)
            return
        }
        if (node !is Element) return
        when {
            node.metaAttr("role") in ROLES_TO_SKIP -> {
                Unit
            }

            !node.isNamed("span") -> {
                childNodes(node).forEach { collectSpans(it, offsetMs, syllables, untimed) }
            }

            else -> {
                val begin = node.timingAttr("begin").let(::ttmlTime)
                if (begin == null) {
                    childNodes(node).forEach { collectSpans(it, offsetMs, syllables, untimed) }
                } else {
                    val text = node.textContent.orEmpty()
                    val next = node.nextSibling
                    val trailing =
                        text.lastOrNull()?.isWhitespace() == true ||
                            (next?.nodeType == Node.TEXT_NODE && next.textContent?.firstOrNull()?.isWhitespace() == true)
                    syllables +=
                        TimedText(
                            text = text,
                            startMs = begin + offsetMs,
                            endMs = node.timingAttr("end").let(::ttmlTime)?.plus(offsetMs),
                            trailingSpace = trailing,
                        )
                }
            }
        }
    }

    private fun firstSpanBegin(paragraph: Element): Long? =
        childElements(paragraph)
            .filter { it.isNamed("span") }
            .mapNotNull { it.timingAttr("begin").let(::ttmlTime) }
            .minOrNull()

    private fun childNodes(element: Element): List<Node> {
        val result = mutableListOf<Node>()
        var child = element.firstChild
        while (child != null) {
            result += child
            child = child.nextSibling
        }
        return result
    }

    private fun childElements(element: Element): List<Element> = childNodes(element).filterIsInstance<Element>()

    private fun findChild(
        parent: Element?,
        localName: String,
    ): Element? = parent?.let { childElements(it).firstOrNull { child -> child.isNamed(localName) } }

    private fun Element.isNamed(name: String): Boolean = (localName ?: nodeName.substringAfterLast(':')) == name

    private fun Element.timingAttr(name: String): String = attributeValue(name)

    private fun Element.metaAttr(name: String): String = attributeValue(name)

    /** Matches attributes by local name so `ttm:role` works whatever namespace prefix the file uses. */
    private fun Element.attributeValue(name: String): String {
        getAttribute(name).takeIf { it.isNotBlank() }?.let { return it }
        var index = 0
        while (index < attributes.length) {
            val attribute = attributes.item(index)
            if (attribute.localName == name || attribute.nodeName.substringAfterLast(':') == name) return attribute.nodeValue
            index++
        }
        return ""
    }

    /** Clock time ("1:02.345"), offset time ("9.446s", "9446ms") and bare seconds ("9.446"). */
    private fun ttmlTime(value: String?): Long? {
        val time = value?.trim().orEmpty()
        if (time.isEmpty()) return null
        val seconds =
            when {
                time.endsWith("ms", ignoreCase = true) -> {
                    time.dropLast(2).toDoubleOrNull()?.div(1000.0)
                }

                time.endsWith("s", ignoreCase = true) -> {
                    time.dropLast(1).toDoubleOrNull()
                }

                ':' in time -> {
                    val parts = time.split(':').map { it.toDoubleOrNull() ?: return null }
                    if (parts.size > 3) return null
                    parts.fold(0.0) { total, part -> total * 60 + part }
                }

                else -> {
                    time.toDoubleOrNull()
                }
            } ?: return null
        return (seconds * 1000).roundToLong()
    }
}
