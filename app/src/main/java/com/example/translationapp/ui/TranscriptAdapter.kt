package com.example.translationapp.ui

import android.animation.ValueAnimator
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.example.translationapp.R
import com.example.translationapp.databinding.ItemTranscriptBinding
import com.example.translationapp.pipeline.TurnResult

class TranscriptAdapter : RecyclerView.Adapter<TranscriptAdapter.VH>() {

    private val rows = TranscriptRowStore()
    private val flashedIds = mutableSetOf<Int>()

    fun add(turn: TurnResult) {
        notify(rows.add(turn))
    }

    fun showStreamingText(text: String, meta: String) {
        notify(rows.showStreamingText(text, meta))
    }

    fun showFinalAsrText(text: String, meta: String) {
        notify(rows.showFinalAsrText(text, meta))
    }

    fun markContextSent(text: String, meta: String) {
        notify(rows.markContextSent(text, meta))
    }

    fun completeLiveTurn(turn: TurnResult) {
        notify(rows.completeLiveTurn(turn))
    }

    inner class VH(val binding: ItemTranscriptBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemTranscriptBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val row = rows.rowAt(position)
        holder.binding.srcText.text = row.srcText
        holder.binding.tgtText.text = row.tgtText
        holder.binding.metaText.text = row.metaText
        bindCardState(holder, row)
    }

    override fun getItemCount(): Int = rows.count()

    private fun notify(change: TranscriptRowStore.Change) {
        if (change.inserted) {
            notifyItemInserted(change.index)
        } else {
            notifyItemChanged(change.index)
        }
    }

    private fun bindCardState(holder: VH, row: TranscriptRowStore.Row) {
        val context = holder.binding.root.context
        val defaultColor = ContextCompat.getColor(context, R.color.bg_card)
        val listeningColor = ContextCompat.getColor(context, R.color.bg_tab_selected)
        val sentColor = ContextCompat.getColor(context, R.color.mt_context_sent)
        val baseColor = if (
            row.state == TranscriptRowStore.RowState.LISTENING ||
            row.state == TranscriptRowStore.RowState.FINAL_ASR
        ) {
            listeningColor
        } else {
            defaultColor
        }

        val flashId = row.flashId
        if (row.state == TranscriptRowStore.RowState.SENT_TO_MT && flashId != null && flashedIds.add(flashId)) {
            holder.binding.root.setCardBackgroundColor(sentColor)
            ValueAnimator.ofArgb(sentColor, defaultColor).apply {
                duration = CONTEXT_SENT_FLASH_MS
                addUpdateListener { animator ->
                    holder.binding.root.setCardBackgroundColor(animator.animatedValue as Int)
                }
                start()
            }
        } else {
            holder.binding.root.setCardBackgroundColor(baseColor)
        }
    }

    private companion object {
        const val CONTEXT_SENT_FLASH_MS = 650L
    }
}
