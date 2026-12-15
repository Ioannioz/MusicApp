package com.example.myapplication.adapter

import android.graphics.Color
import android.graphics.Typeface
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.example.myapplication.R

data class LrcLine(val timeMs: Long, val text: String, val isInstrumentalBeat: Boolean = false)

class SyncedLrcAdapter(
    private var lines: List<LrcLine>,
    private var accentColorHex: String = "#1DB954",
    private val onLineClick: ((LrcLine) -> Unit)? = null
) : RecyclerView.Adapter<SyncedLrcAdapter.LrcViewHolder>() {

    private var activeIndex = -1

    class LrcViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val textLine: TextView = itemView as TextView
    }

    fun updateData(newLines: List<LrcLine>, newAccentHex: String) {
        this.lines = newLines
        this.accentColorHex = newAccentHex
        this.activeIndex = -1
        notifyDataSetChanged()
    }

    fun setActiveIndex(newIndex: Int): Boolean {
        if (newIndex != activeIndex && newIndex in lines.indices) {
            val oldIdx = activeIndex
            activeIndex = newIndex
            if (oldIdx in lines.indices) notifyItemChanged(oldIdx, "HIGHLIGHT_CHANGE")
            notifyItemChanged(activeIndex, "HIGHLIGHT_CHANGE")
            return true
        }
        return false
    }

    fun getActiveIndex(): Int = activeIndex

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): LrcViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_synced_lyric, parent, false)
        return LrcViewHolder(view)
    }

    override fun onBindViewHolder(holder: LrcViewHolder, position: Int, payloads: MutableList<Any>) {
        if (payloads.contains("HIGHLIGHT_CHANGE")) {
            applyHighlighting(holder, position)
        } else {
            super.onBindViewHolder(holder, position, payloads)
        }
    }

    override fun onBindViewHolder(holder: LrcViewHolder, position: Int) {
        val item = lines[position]
        holder.textLine.text = item.text

        applyHighlighting(holder, position)

        holder.textLine.setOnClickListener {
            onLineClick?.invoke(item)
        }
    }

    private fun applyHighlighting(holder: LrcViewHolder, position: Int) {
        val isActive = (position == activeIndex)
        holder.textLine.animate().cancel()
        holder.textLine.textSize = 16f

        if (isActive) {
            val color = try { Color.parseColor(accentColorHex) } catch (_: Exception) { Color.parseColor("#1DB954") }
            holder.textLine.setTextColor(color)
            holder.textLine.setTypeface(null, Typeface.BOLD)
            holder.textLine.animate()
                .scaleX(1.08f)
                .scaleY(1.08f)
                .alpha(1.0f)
                .setDuration(220)
                .start()
        } else {
            holder.textLine.setTextColor(Color.parseColor("#B3B3B3"))
            holder.textLine.setTypeface(null, Typeface.NORMAL)
            holder.textLine.scaleX = 1.0f
            holder.textLine.scaleY = 1.0f
            holder.textLine.alpha = 0.55f
        }
    }

    override fun getItemCount(): Int = lines.size
}
