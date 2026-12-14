package com.aegisticker.app.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.aegisticker.app.data.PackRepository
import com.aegisticker.app.data.Sticker
import com.aegisticker.app.data.StickerPack
import com.aegisticker.app.databinding.ItemStickerBinding

/** Grid of the stickers of one pack. */
class StickerGridAdapter(
    private val repository: PackRepository,
    private val onStickerClick: (Sticker) -> Unit,
    private val onStickerLongClick: (Sticker) -> Unit,
) : RecyclerView.Adapter<StickerGridAdapter.Holder>() {

    private var pack: StickerPack? = null

    fun submitPack(newPack: StickerPack?) {
        val previous = pack?.stickers.orEmpty()
        val updated = newPack?.stickers.orEmpty()
        pack = newPack
        val diff = DiffUtil.calculateDiff(
            object : DiffUtil.Callback() {
                override fun getOldListSize(): Int = previous.size

                override fun getNewListSize(): Int = updated.size

                override fun areItemsTheSame(oldPosition: Int, newPosition: Int): Boolean =
                    previous[oldPosition].fileName == updated[newPosition].fileName

                override fun areContentsTheSame(oldPosition: Int, newPosition: Int): Boolean =
                    previous[oldPosition] == updated[newPosition]
            },
        )
        diff.dispatchUpdatesTo(this)
    }

    override fun getItemCount(): Int = pack?.stickers?.size ?: 0

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(ItemStickerBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val currentPack = pack ?: return
        holder.bind(currentPack, currentPack.stickers[position])
    }

    inner class Holder(private val binding: ItemStickerBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(pack: StickerPack, sticker: Sticker) {
            binding.stickerBadge.isVisible = sticker.animated
            binding.stickerImage.setImageBitmap(
                ThumbnailLoader.load(
                    repository.stickerFile(pack.identifier, sticker.fileName),
                    sampleSize = 2,
                ),
            )
            binding.root.setOnClickListener { onStickerClick(sticker) }
            binding.root.setOnLongClickListener {
                onStickerLongClick(sticker)
                true
            }
        }
    }
}
