package com.wangzan101.mika.voice

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FastSpeechChunkerTest {
    @Test fun stripsMarkdownSyntaxCleanlyForVietnameseSpeech() {
        val md = """
            ## Kết quả kiểm tra
            **Xin chào bác!** Cháu đã mở [Zalo](https://zalo.me/app) và kiểm tra `tin nhắn` mới nhất:
            - Không có đường dẫn lừa đảo https://bad.example/phish
            - Số dư *an toàn* 100%
        """.trimIndent()

        val plain = FastSpeechChunker.stripMarkdown(md)
        assertFalse(plain.contains("**"))
        assertFalse(plain.contains("##"))
        assertFalse(plain.contains("`"))
        assertFalse(plain.contains("https://"))
        assertTrue(plain.contains("Kết quả kiểm tra"))
        assertTrue(plain.contains("Xin chào bác!"))
        assertTrue(plain.contains("Cháu đã mở Zalo và kiểm tra tin nhắn mới nhất:"))
        assertTrue(plain.contains("Số dư an toàn 100%"))
    }

    @Test fun splitsEagerFirstSentenceWithin68Characters() {
        val text = "Xin chào bác! Cháu đã mở ứng dụng Zalo và gửi tin nhắn cho con gái bác rồi ạ. Bác cần cháu giúp thêm việc gì nữa không ạ?"
        val chunks = FastSpeechChunker.chunk(text)

        assertEquals("Xin chào bác!", chunks.first())
        assertTrue(chunks.first().length <= FastSpeechChunker.FIRST_CHUNK_MAX_CHARS)
        assertTrue(chunks.size >= 2)
    }

    @Test fun cutsLongUnpunctuatedOpeningWithin68CharactersWithoutSplittingWords() {
        val longOpening = "Dạ thưa bác hôm nay thời tiết tại thành phố Hồ Chí Minh rất đẹp trời nắng nhẹ và không có mưa vào buổi chiều tối"
        val chunks = FastSpeechChunker.chunk(longOpening)

        assertTrue(chunks.first().length <= FastSpeechChunker.FIRST_CHUNK_MAX_CHARS)
        assertEquals(longOpening, chunks.joinToString(" "))
    }

    @Test fun doesNotSplitInsideDecimalNumbers() {
        val text = "Nhiệt độ hôm nay là 32.5 độ C. Trời nắng đẹp."
        val chunks = FastSpeechChunker.chunk(text)

        assertEquals("Nhiệt độ hôm nay là 32.5 độ C.", chunks.first())
        assertEquals("Trời nắng đẹp.", chunks[1])
    }

    @Test fun streamingAutoReaderEmitsSentencesIncrementallyAndFlushesTail() = runTest {
        val spoken = mutableListOf<String>()
        val reader = StreamingAutoReader(this) { sentence ->
            spoken += sentence
        }

        reader.onDelta("**Xin chào ")
        reader.onDelta("bác!** ")
        reader.onDelta("Cháu đang mở Zalo giúp bác ngay bây giờ")
        reader.finishAndAwait()

        assertTrue(reader.hasSpoken)
        assertEquals(
            listOf("Xin chào bác!", "Cháu đang mở Zalo giúp bác ngay bây giờ"),
            spoken,
        )
    }
}
