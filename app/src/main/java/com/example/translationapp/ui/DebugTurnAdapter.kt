package com.example.translationapp.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.translationapp.databinding.ItemDebugTurnBinding
import com.example.translationapp.debug.DebugBus

/** Renders one [DebugBus.TurnEntry] per card: direction, MT in/out text, per-stage latencies. */
class DebugTurnAdapter : ListAdapter<DebugBus.TurnEntry, DebugTurnAdapter.VH>(DIFF) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemDebugTurnBinding.inflate(
            LayoutInflater.from(parent.context), parent, false,
        )
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(getItem(position))

    class VH(private val b: ItemDebugTurnBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(t: DebugBus.TurnEntry) {
            b.tvTurnHead.text = "#${t.index}   ${t.src}→${t.tgt}"
            b.tvTurnE2e.text = "${t.totalMs}ms"
            b.tvRawText.text = "ASR   ${t.rawSrcText}"
            b.tvSrcText.text = "MT←   ${t.srcText}"
            b.tvTgtText.text = "MT→   ${t.tgtText}"
            b.tvTtsText.text = "TTS←  ${t.ttsInputText}"
            b.tvStages.text =
                "ASR ${t.asrMs} · MT ${t.mtMs} · TTS ${t.ttsMs} · TTFA ${t.ttfaMs}\n" +
                    "ASR audio ${t.asrAudioMs}ms · finalize ${t.asrFinalizeLatencyMs}ms · rtf " +
                    String.format(java.util.Locale.US, "%.3f", t.asrRtf)
        }
    }

    private companion object {
        val DIFF = object : DiffUtil.ItemCallback<DebugBus.TurnEntry>() {
            override fun areItemsTheSame(a: DebugBus.TurnEntry, b: DebugBus.TurnEntry) =
                a.index == b.index

            override fun areContentsTheSame(a: DebugBus.TurnEntry, b: DebugBus.TurnEntry) = a == b
        }
    }
}
