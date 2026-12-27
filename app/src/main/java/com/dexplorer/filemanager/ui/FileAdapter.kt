package com.dexplorer.filemanager.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.dexplorer.filemanager.R
import com.dexplorer.filemanager.core.formatSize
import com.dexplorer.filemanager.core.formatTime
import com.dexplorer.filemanager.core.kindLabel
import com.dexplorer.filemanager.databinding.ItemFileBinding
import java.io.File

class FileAdapter(
    private val onOpen: (File) -> Unit,
    private val onMenu: (File, android.view.View) -> Unit,
    private val onSelectionChanged: (Int) -> Unit,
    private val onActivate: () -> Unit = {}
) : RecyclerView.Adapter<FileAdapter.Holder>() {
    private var files: List<File> = emptyList()
    private val selected = linkedSetOf<String>()
    val hasSelection get() = selected.isNotEmpty()
    val selectedFiles get() = files.filter { selected.contains(it.absolutePath) }

    fun submit(items: List<File>) {
        val old = files
        files = items
        selected.retainAll(items.map { it.absolutePath }.toSet())
        DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize() = old.size
            override fun getNewListSize() = items.size
            override fun areItemsTheSame(oldItemPosition: Int, newItemPosition: Int) = old[oldItemPosition].absolutePath == items[newItemPosition].absolutePath
            override fun areContentsTheSame(oldItemPosition: Int, newItemPosition: Int) = old[oldItemPosition].let { it.length() == items[newItemPosition].length() && it.lastModified() == items[newItemPosition].lastModified() }
        }).dispatchUpdatesTo(this)
        onSelectionChanged(selected.size)
    }

    fun toggle(file: File) {
        val path = file.absolutePath
        if (!selected.add(path)) selected.remove(path)
        notifyItemChanged(files.indexOfFirst { it.absolutePath == path })
        onSelectionChanged(selected.size)
    }

    fun clearSelection() {
        val previous = selected.toSet()
        selected.clear()
        files.forEachIndexed { index, file -> if (file.absolutePath in previous) notifyItemChanged(index) }
        onSelectionChanged(0)
    }

    fun selectAll() {
        selected.clear()
        selected.addAll(files.map { it.absolutePath })
        notifyItemRangeChanged(0, files.size)
        onSelectionChanged(selected.size)
    }

    fun invertSelection() {
        files.forEach { if (!selected.add(it.absolutePath)) selected.remove(it.absolutePath) }
        notifyItemRangeChanged(0, files.size)
        onSelectionChanged(selected.size)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(ItemFileBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun getItemCount() = files.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val file = files[position]
        val isSelected = file.absolutePath in selected
        holder.binding.fileName.text = file.name.ifEmpty { file.path }
        holder.binding.fileIcon.text = file.kindLabel()
        holder.binding.fileDetails.text = if (file.isDirectory) {
            val count = file.listFiles()?.size
            "${if (count == null) "无读取权限" else "$count 项"} · ${formatTime(file.lastModified())}"
        } else "${formatSize(file.length())} · ${formatTime(file.lastModified())}"
        holder.binding.selectedCheck.isVisible = selected.isNotEmpty()
        holder.binding.selectedCheck.isChecked = isSelected
        holder.binding.card.isChecked = isSelected
        holder.binding.card.setCardBackgroundColor(holder.itemView.context.getColor(if (isSelected) R.color.accent_soft else R.color.paper))
        holder.binding.card.setOnClickListener { onActivate(); if (hasSelection) toggle(file) else onOpen(file) }
        holder.binding.card.setOnLongClickListener { onActivate(); toggle(file); true }
        holder.binding.itemMenu.setOnClickListener { onActivate(); onMenu(file, it) }
    }

    class Holder(val binding: ItemFileBinding) : RecyclerView.ViewHolder(binding.root)
}
