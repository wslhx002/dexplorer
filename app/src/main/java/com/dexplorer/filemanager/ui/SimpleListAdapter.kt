package com.dexplorer.filemanager.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.dexplorer.filemanager.databinding.ItemSimpleBinding

data class SimpleRow(val id: String, val title: String, val subtitle: String = "", val detail: String = "")

class SimpleListAdapter(private val onClick: (SimpleRow) -> Unit, private val onLongClick: (SimpleRow) -> Boolean = { false }) : RecyclerView.Adapter<SimpleListAdapter.Holder>() {
    private val rows = mutableListOf<SimpleRow>()
    fun submit(items: List<SimpleRow>) {
        rows.clear()
        rows.addAll(items)
        notifyDataSetChanged()
    }
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(ItemSimpleBinding.inflate(LayoutInflater.from(parent.context), parent, false))
    override fun getItemCount() = rows.size
    override fun onBindViewHolder(holder: Holder, position: Int) {
        val row = rows[position]
        holder.binding.title.text = row.title
        holder.binding.subtitle.text = row.subtitle
        holder.binding.subtitle.isVisible = row.subtitle.isNotEmpty()
        holder.binding.detail.text = row.detail
        holder.binding.detail.isVisible = row.detail.isNotEmpty()
        holder.binding.root.setOnClickListener { onClick(row) }
        holder.binding.root.setOnLongClickListener { onLongClick(row) }
    }
    class Holder(val binding: ItemSimpleBinding) : RecyclerView.ViewHolder(binding.root)
}
