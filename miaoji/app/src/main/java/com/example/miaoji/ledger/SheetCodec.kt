package com.example.miaoji.ledger

import java.io.*
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.util.zip.*
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler

internal const val MAX_DOCUMENT = 20 * 1024 * 1024
internal fun InputStream.limited(limit: Int = MAX_DOCUMENT): ByteArray {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val n = read(buffer)
        if (n < 0) break
        require(output.size() + n <= limit) { "文件过大，请分段导入" }
        output.write(buffer, 0, n)
    }
    return output.toByteArray()
}

internal object SheetCodec {
    fun rows(bytes: ByteArray): List<List<String>> {
        require(bytes.size in 1..MAX_DOCUMENT)
        if (bytes[0] == 0x50.toByte() && bytes.getOrNull(1) == 0x4b.toByte()) return excel(bytes)
        val text = when (bytes[0].toInt() and 255) {
            0xff, 0xfe -> String(bytes, Charsets.UTF_16)
            else -> try { Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString() }
                catch (_: java.nio.charset.CharacterCodingException) { String(bytes, Charset.forName("GB18030")) }
        }.removePrefix("\uFEFF")
        require('\u0000' !in text)
        val separator = if (text.lineSequence().take(60).any { it.contains("交易时间\t") }) '\t' else ','
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val value = StringBuilder()
        var quoted = false
        var i = 0
        var cells = 0
        while (i <= text.length) {
            val c = text.getOrNull(i++) ?: '\n'
            when {
                c == '"' && quoted && text.getOrNull(i) == '"' -> { value.append('"'); i++ }
                c == '"' && (quoted || value.isEmpty()) -> quoted = !quoted
                !quoted && (c == separator || c == '\n' || c == '\r') -> {
                    require(++cells <= 600000 && row.size < 128 && rows.size <= 50000)
                    row.add(value.toString())
                    value.clear()
                    if (c != separator) {
                        if (c == '\r' && text.getOrNull(i) == '\n') i++
                        if (row.any { it.isNotBlank() }) rows.add(row)
                        row = mutableListOf()
                    }
                }
                else -> value.append(c)
            }
        }
        require(!quoted)
        return rows
    }

    // Only read text, never evaluate formulas or follow workbook links.
    private fun excel(bytes: ByteArray): List<List<String>> {
        var strings: ByteArray? = null
        var sheet: ByteArray? = null
        var size = 0
        var parts = 0
        ZipInputStream(bytes.inputStream()).use { zip ->
            while (true) {
                val name = zip.nextEntry?.name ?: break
                require(++parts < 512)
                val xml = zip.limited(32 * 1024 * 1024 - size)
                size += xml.size
                if (name == "xl/sharedStrings.xml") strings = xml
                if (name == "xl/worksheets/sheet1.xml" || sheet == null && name.matches(Regex("xl/worksheets/sheet\\d+.xml"))) sheet = xml
            }
        }
        val pool = mutableListOf<String>()
        val result = mutableListOf<List<String>>()
        var cells = 0
        var expanded = 0
        var slots = 0
        fun parse(xml: ByteArray, shared: Boolean) {
            val text = String(xml, Charsets.UTF_8)
            require('\u0000' !in text && !text.contains("<!DOCTYPE", true))
            val parser = SAXParserFactory.newInstance().apply { isNamespaceAware = true }.newSAXParser()
            parser.parse(org.xml.sax.InputSource(StringReader(text)), object : DefaultHandler() {
                var row = mutableListOf<String>()
                val value = StringBuilder()
                var reading = false
                var type = ""
                var column = 0
                override fun resolveEntity(publicId: String?, systemId: String?) = throw SAXException("External XML")
                override fun startElement(uri: String?, name: String, q: String?, a: Attributes) {
                    when (name) {
                        "si" -> value.clear()
                        "row" -> row = mutableListOf()
                        "c" -> {
                            value.clear()
                            type = a.getValue("t").orEmpty()
                            val letters = a.getValue("r").orEmpty().takeWhile { it in 'A'..'Z' }
                            column = if (letters.isEmpty()) row.size else letters.fold(0) { n, c -> 26*n + (c-'A') + 1 } - 1
                            require(column in 0..127)
                        }
                        "f" -> type = "formula"
                        "v", "t" -> reading = true
                    }
                }
                override fun characters(chars: CharArray, start: Int, length: Int) {
                    if (reading) { require(value.length + length <= 32768); value.append(chars, start, length) }
                }
                override fun endElement(uri: String?, name: String, q: String?) {
                    when (name) {
                        "t", "v" -> reading = false
                        "si" -> if (shared) { require(pool.size < 300000); pool.add(value.toString()) }
                        "c" -> if (!shared) {
                            val content = when (type) {
                                "s" -> pool[value.toString().toInt()]
                                "formula", "e" -> ""
                                else -> value.toString()
                            }
                            expanded += content.length
                            require(++cells <= 600000 && expanded <= MAX_DOCUMENT)
                            while (row.size <= column) {
                                require(++slots <= 800000)
                                row.add("")
                            }
                            row[column] = content
                        }
                        "row" -> if (!shared && row.any { it.isNotBlank() }) {
                            require(result.size < 50000)
                            result.add(row)
                        }
                    }
                }
            })
        }
        strings?.let { parse(it, true) }
        parse(requireNotNull(sheet), false)
        return result
    }

    fun write(rows: Sequence<List<String>>, output: OutputStream, excel: Boolean) {
        if (!excel) {
            val writer = output.bufferedWriter()
            writer.write("\uFEFF")
            for (row in rows) {
                writer.write(row.joinToString(",") { text ->
                    val safe = if (text.trimStart().firstOrNull() in listOf('=', '+', '-', '@', '\'')) "'$text" else text
                    "\"" + safe.replace("\"", "\"\"") + "\""
                })
                writer.write("\r\n")
            }
            writer.flush()
            return
        }
        val main = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
        val rel = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
        val zip = ZipOutputStream(object : FilterOutputStream(output) {
            override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)
            override fun close() = flush()
        })
        val writer = zip.bufferedWriter()
        fun part(name: String, body: String) {
            writer.flush()
            zip.putNextEntry(ZipEntry(name))
            writer.write(body)
        }
        fun link(type: String, target: String) = """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="$rel/$type" Target="$target"/></Relationships>"""
        part("[Content_Types].xml", """<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/></Types>""")
        part("_rels/.rels", link("officeDocument","xl/workbook.xml"))
        part("xl/workbook.xml", """<workbook xmlns="$main" xmlns:r="$rel"><sheets><sheet name="喵计账单" sheetId="1" r:id="rId1"/></sheets></workbook>""")
        part("xl/_rels/workbook.xml.rels", link("worksheet","worksheets/sheet1.xml"))
        part("xl/worksheets/sheet1.xml", """<worksheet xmlns="$main"><cols><col min="1" max="16" width="23" customWidth="1"/></cols><sheetData>""")
        for ((index,row) in rows.withIndex()) {
            writer.write("<row r=\"${index+1}\">")
            for ((col,text) in row.withIndex()) {
                val address = ('A' + col).toString() + (index+1)
                if (index > 0 && col == 2) writer.write("""<c r="$address"><v>$text</v></c>""")
                else {
                    val escaped = text.filter { it >= ' ' || it in "\t\r\n" }.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;")
                    writer.write("""<c r="$address" t="inlineStr"><is><t xml:space="preserve">$escaped</t></is></c>""")
                }
            }
            writer.write("</row>")
        }
        writer.write("</sheetData></worksheet>")
        writer.flush()
        zip.close()
    }
}
