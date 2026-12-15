package com.example.myassistant.data

import java.io.ByteArrayOutputStream
import java.util.zip.Deflater
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalDocumentReaderTest {
    @Test fun reads_plain_content_stream_between_real_delimiters() {
        val sample = "Odisha train ticket PNR 482910"
        val stream = "BT ($sample) Tj ET"
        val pdf = "%PDF-1.4\n1 0 obj << /Length ${stream.length} >>\nstream\r\n$stream\r\nendstream\nendobj\n%%EOF"
        val extracted = LocalDocumentReader.extractPdfText(pdf.toByteArray(Charsets.ISO_8859_1))
        org.junit.Assert.assertEquals(sample, extracted)
    }


    @Test
    fun extracts_uncompressed_pdf_text_operators() {
        val fakePdf = "%PDF-1.4\nBT /F1 12 Tf (Electricity bill due on Dec 15) Tj [(Amount: ) 10 (1450 INR)] TJ ET\n%%EOF"
        val extracted = LocalDocumentReader.extractPdfText(fakePdf.toByteArray(Charsets.ISO_8859_1))
        assertTrue(extracted.contains("Electricity bill due on Dec 15"))
        assertTrue(extracted.contains("Amount: 1450 INR"))
    }

    @Test
    fun extracts_flate_compressed_pdf_stream_text() {
        val streamText = "BT (Odisha train ticket PNR 482910) Tj ET".toByteArray(Charsets.ISO_8859_1)
        val deflater = Deflater()
        deflater.setInput(streamText)
        deflater.finish()
        val compressed = ByteArrayOutputStream()
        val buf = ByteArray(256)
        while (!deflater.finished()) {
            val n = deflater.deflate(buf)
            if (n > 0) compressed.write(buf, 0, n)
        }
        deflater.end()

        val pdf = ByteArrayOutputStream().apply {
            write("%PDF-1.4\n1 0 obj << /Filter /FlateDecode >>\nstream\n".toByteArray(Charsets.ISO_8859_1))
            write(compressed.toByteArray())
            write("\nendstream\nendobj\n%%EOF".toByteArray(Charsets.ISO_8859_1))
        }.toByteArray()

        val extracted = LocalDocumentReader.extractPdfText(pdf)
        assertTrue(extracted.contains("Odisha train ticket PNR 482910"))
    }

    @Test
    fun unescapes_backslash_before_n_without_converting_to_newline() {
        val fakePdf = "%PDF-1.4\nBT (Path C:\\\\notes\\\\new.txt) Tj ET\n%%EOF"
        val extracted = LocalDocumentReader.extractPdfText(fakePdf.toByteArray(Charsets.ISO_8859_1))
        assertTrue(extracted.contains("""Path C:\notes\new.txt"""))
    }
}
