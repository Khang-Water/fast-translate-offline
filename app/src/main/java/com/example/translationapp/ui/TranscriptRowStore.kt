package com.example.translationapp.ui

import com.example.translationapp.pipeline.TurnResult

class TranscriptRowStore {
    private val items = mutableListOf<Row>()
    private var liveIndex: Int? = null
    private var nextFlashId = 1

    fun add(turn: TurnResult): Change {
        items.add(turn.toRow(RowState.COMPLETE))
        liveIndex = null
        return Change(items.lastIndex, inserted = true)
    }

    fun showStreamingText(text: String, meta: String): Change =
        upsertLive(
            Row(
                srcText = text,
                tgtText = "Đang nghe...",
                metaText = meta,
                state = RowState.LISTENING,
                flashId = null,
            ),
        )

    fun showFinalAsrText(text: String, meta: String): Change =
        upsertLive(
            Row(
                srcText = text,
                tgtText = "Đang dịch...",
                metaText = meta,
                state = RowState.FINAL_ASR,
                flashId = null,
            ),
        )

    fun markContextSent(text: String, meta: String): Change =
        upsertLive(
            Row(
                srcText = text,
                tgtText = "Đang dịch...",
                metaText = meta,
                state = RowState.SENT_TO_MT,
                flashId = nextFlashId++,
            ),
        )

    fun completeLiveTurn(turn: TurnResult): Change {
        val row = turn.toRow(RowState.COMPLETE)
        val index = liveIndex
        return if (index == null || index !in items.indices) {
            items.add(row)
            liveIndex = null
            Change(items.lastIndex, inserted = true)
        } else {
            items[index] = row
            liveIndex = null
            Change(index, inserted = false)
        }
    }

    fun rowAt(position: Int): Row = items[position]

    fun count(): Int = items.size

    fun snapshot(): List<Snapshot> = items.map {
        Snapshot(
            srcText = it.srcText,
            tgtText = it.tgtText,
            metaText = it.metaText,
            state = it.state,
        )
    }

    private fun upsertLive(row: Row): Change {
        val index = liveIndex
        return if (index == null || index !in items.indices) {
            items.add(row)
            liveIndex = items.lastIndex
            Change(items.lastIndex, inserted = true)
        } else {
            items[index] = row
            Change(index, inserted = false)
        }
    }

    private fun TurnResult.toRow(state: RowState): Row =
        Row(
            srcText = srcText,
            tgtText = tgtText,
            metaText = "ASR ${asrMs}ms - MT ${mtMs}ms - TTS ${ttsMs}ms - ttfa ${ttfaMs}ms - E2E ${totalMs}ms",
            state = state,
            flashId = null,
        )

    data class Change(
        val index: Int,
        val inserted: Boolean,
    )

    data class Snapshot(
        val srcText: String,
        val tgtText: String,
        val metaText: String,
        val state: RowState,
    )

    data class Row(
        val srcText: String,
        val tgtText: String,
        val metaText: String,
        val state: RowState,
        val flashId: Int?,
    )

    enum class RowState {
        LISTENING,
        FINAL_ASR,
        SENT_TO_MT,
        COMPLETE,
    }
}
