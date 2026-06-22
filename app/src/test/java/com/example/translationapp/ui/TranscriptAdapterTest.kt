package com.example.translationapp.ui

import com.example.translationapp.engine.Lang
import com.example.translationapp.pipeline.TurnResult
import org.junit.Assert.assertEquals
import org.junit.Test

class TranscriptAdapterTest {
    @Test
    fun liveTranscriptRowIsUpdatedAndCompletedInPlace() {
        val rows = TranscriptRowStore()

        rows.showStreamingText("xin", "Dang nghe")
        rows.showStreamingText("xin chao", "Dang nghe")

        assertEquals(1, rows.count())
        assertEquals(
            TranscriptRowStore.Snapshot(
                srcText = "xin chao",
                tgtText = "Đang nghe...",
                metaText = "Dang nghe",
                state = TranscriptRowStore.RowState.LISTENING,
            ),
            rows.snapshot().single(),
        )

        rows.markContextSent("xin chao", "Da gui sang MT")

        assertEquals(1, rows.count())
        assertEquals(TranscriptRowStore.RowState.SENT_TO_MT, rows.snapshot().single().state)
        assertEquals("Đang dịch...", rows.snapshot().single().tgtText)

        rows.completeLiveTurn(
            TurnResult(
                srcText = "xin chao",
                tgtText = "hello",
                src = Lang.VI,
                tgt = Lang.EN,
                asrMs = 10,
                mtMs = 20,
                ttsMs = 30,
                ttfaMs = 5,
            ),
        )

        assertEquals(1, rows.count())
        assertEquals(TranscriptRowStore.RowState.COMPLETE, rows.snapshot().single().state)
        assertEquals("hello", rows.snapshot().single().tgtText)
    }
}
