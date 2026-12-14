package com.aegisticker.app.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.aegisticker.app.R
import com.aegisticker.app.data.PackRepository
import com.aegisticker.app.data.StickerPack
import com.aegisticker.app.databinding.ItemPackBinding
import com.aegisticker.app.validation.StickerSpec

/** List of packs on the main screen. */
class PackListAdapter(
    private val repository: PackRepository,
    private val onPackClick: (StickerPack) -> Unit,
) : ListAdapter<StickerPack, PackListAdapter.Holder>(DIFF) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(ItemPackBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class Holder(private val binding: ItemPackBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(pack: StickerPack) {
            val context = binding.root.context
            binding.packName.text = pack.name
            binding.packSubtitle.text = context.resources.getQuantityString(
                R.plurals.label_sticker_count,
                pack.stickerCount,
                pack.stickerCount,
                StickerSpec.MAX_STICKERS_PER_PACK,
            )
            binding.packBadge.isVisible = pack.animated
            binding.packIcon.setImageBitmap(
                ThumbnailLoader.load(repository.trayFile(pack), sampleSize = 1),
            )
            binding.root.setOnClickListener { onPackClick(pack) }
        }
    }

    private companion object {
        val DIFF = object : DiffUtil.ItemCallback<StickerPack>() {
            override fun areItemsTheSame(oldItem: StickerPack, newItem: StickerPack): Boolean =
                oldItem.identifier == newItem.identifier

            override fun areContentsTheSame(oldItem: StickerPack, newItem: StickerPack): Boolean =
                oldItem == newItem
        }
    }
}
