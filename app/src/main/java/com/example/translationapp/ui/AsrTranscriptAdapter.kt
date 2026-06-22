package com.example.translationapp.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.example.translationapp.databinding.ItemTranscriptBinding

class AsrTranscriptAdapter : RecyclerView.Adapter<AsrTranscriptAdapter.VH>() {
    private val items = mutableListOf<AsrTranscriptItem>()
    private var partialIndex: Int? = null

    fun clear() {
        items.clear()
        partialIndex = null
        notifyDataSetChanged()
    }

    fun showPartial(text: String, meta: String) {
        val item = AsrTranscriptItem(
            srcText = text,
            tgtText = "Dang nghe",
            metaText = meta,
        )
        val index = partialIndex
        if (index == null || index !in items.indices) {
            items.add(item)
            partialIndex = items.lastIndex
            notifyItemInserted(items.lastIndex)
        } else {
            items[index] = item
            notifyItemChanged(index)
        }
    }

    fun addFinal(text: String, mtSignal: String, meta: String) {
        val item = AsrTranscriptItem(
            srcText = text,
            tgtText = "Hoan chinh cau - $mtSignal",
            metaText = meta,
        )
        val index = partialIndex
        if (index == null || index !in items.indices) {
            items.add(item)
            notifyItemInserted(items.lastIndex)
        } else {
            items[index] = item
            notifyItemChanged(index)
        }
        partialIndex = null
    }

    fun addStatus(title: String, detail: String) {
        items.add(
            AsrTranscriptItem(
                srcText = title,
                tgtText = "",
                metaText = detail,
            ),
        )
        partialIndex = null
        notifyItemInserted(items.lastIndex)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemTranscriptBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        holder.binding.srcText.text = item.srcText
        holder.binding.tgtText.text = item.tgtText
        holder.binding.metaText.text = item.metaText
    }

    override fun getItemCount(): Int = items.size

    class VH(val binding: ItemTranscriptBinding) : RecyclerView.ViewHolder(binding.root)

    private data class AsrTranscriptItem(
        val srcText: String,
        val tgtText: String,
        val metaText: String,
    )
}
