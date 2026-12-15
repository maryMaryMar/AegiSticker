package com.aegisticker.app

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import com.aegisticker.app.data.PackRepository
import com.aegisticker.app.data.Sticker
import com.aegisticker.app.data.StickerPack
import com.aegisticker.app.databinding.ActivityPackDetailBinding
import com.aegisticker.app.databinding.DialogStickerPreviewBinding
import com.aegisticker.app.media.StickerBitmapOps
import com.aegisticker.app.media.VideoStickerEncoder
import com.aegisticker.app.ui.StickerGridAdapter
import com.aegisticker.app.ui.ThumbnailLoader
import com.aegisticker.app.util.WhatsAppIntents
import com.aegisticker.app.validation.PackValidator
import com.aegisticker.app.validation.StickerSpec
import com.aegisticker.app.validation.StickerValidator
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Pack editor: add media, preview stickers, validate the pack and send it to WhatsApp. */
class PackDetailActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPackDetailBinding
    private lateinit var repository: PackRepository
    private lateinit var gridAdapter: StickerGridAdapter
    private lateinit var videoEncoder: VideoStickerEncoder

    private var pack: StickerPack? = null
    private var busy: Boolean = false

    private val pickMedia = registerForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(StickerSpec.MAX_STICKERS_PER_PACK),
    ) { uris -> if (uris.isNotEmpty()) importMedia(uris) }

    /**
     * WhatsApp requires startActivityForResult: it verifies the sticker pack authority
     * against Activity.getCallingPackage and returns validation errors through the result
     * intent extra [StickerContract.EXTRA_VALIDATION_ERROR].
     */
    private val addStickerPack = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result -> onAddStickerPackResult(result.resultCode, result.data) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPackDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        binding.toolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }

        repository = PackRepository(this)
        videoEncoder = VideoStickerEncoder(this)
        gridAdapter = StickerGridAdapter(
            repository = repository,
            onStickerClick = { sticker -> showStickerPreview(sticker) },
            onStickerLongClick = { sticker -> confirmRemoveSticker(sticker) },
        )
        binding.stickerGrid.layoutManager = GridLayoutManager(this, 4)
        binding.stickerGrid.adapter = gridAdapter

        binding.buttonAddMedia.setOnClickListener { pickMediaFromGallery() }
        binding.buttonAddToWhatsApp.setOnClickListener { addToWhatsApp() }
    }

    override fun onResume() {
        super.onResume()
        refreshPack()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_pack_detail, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        R.id.action_validate -> {
            validateCurrentPack()
            true
        }
        R.id.action_delete -> {
            confirmDeletePack()
            true
        }
        else -> super.onOptionsItemSelected(item)
    }

    private fun refreshPack() {
        val identifier = intent.getStringExtra(EXTRA_PACK_ID) ?: run {
            finish()
            return
        }
        lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) { repository.getPack(identifier) }
            if (loaded == null) {
                toast(getString(R.string.msg_reload_failed))
                finish()
                return@launch
            }
            pack = loaded
            render(loaded)
        }
    }

    private fun render(currentPack: StickerPack) {
        binding.toolbar.title = currentPack.name
        binding.toolbar.subtitle = resources.getQuantityString(
            R.plurals.label_sticker_count,
            currentPack.stickerCount,
            currentPack.stickerCount,
            StickerSpec.MAX_STICKERS_PER_PACK,
        )

        val kind = if (currentPack.animated) {
            getString(R.string.label_animated)
        } else {
            getString(R.string.label_static)
        }
        binding.packSummary.text = getString(R.string.pack_summary, kind, currentPack.publisher)

        val trayMissing = repository.trayFile(currentPack) == null
        val canShare = currentPack.stickerCount >= StickerSpec.MIN_STICKERS_PER_PACK &&
            currentPack.stickerCount <= StickerSpec.MAX_STICKERS_PER_PACK &&
            !trayMissing

        binding.statusHint.isVisible = !canShare
        binding.statusHint.text = when {
            trayMissing -> getString(R.string.status_tray_missing)
            else -> getString(R.string.status_needs_stickers)
        }
        binding.buttonAddToWhatsApp.isEnabled = canShare && !busy
        binding.buttonAddMedia.isEnabled = currentPack.stickerCount < StickerSpec.MAX_STICKERS_PER_PACK && !busy

        gridAdapter.submitPack(currentPack)
        binding.emptyStickers.isVisible = currentPack.stickerCount == 0
    }

    private fun pickMediaFromGallery() {
        if (busy) return
        val currentPack = pack ?: return
        if (currentPack.stickerCount >= StickerSpec.MAX_STICKERS_PER_PACK) {
            toast(
                resources.getQuantityString(
                    R.plurals.msg_max_stickers,
                    StickerSpec.MAX_STICKERS_PER_PACK,
                    StickerSpec.MAX_STICKERS_PER_PACK,
                ),
            )
            return
        }
        pickMedia.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo),
        )
    }

    private fun importMedia(uris: List<Uri>) {
        val currentPack = pack ?: return
        val remaining = StickerSpec.MAX_STICKERS_PER_PACK - currentPack.stickerCount
        if (remaining <= 0) {
            toast(
                resources.getQuantityString(
                    R.plurals.msg_max_stickers,
                    StickerSpec.MAX_STICKERS_PER_PACK,
                    StickerSpec.MAX_STICKERS_PER_PACK,
                ),
            )
            return
        }
        val batch = uris.take(remaining)
        if (batch.size < uris.size) {
            toast(
                resources.getQuantityString(
                    R.plurals.msg_max_stickers,
                    StickerSpec.MAX_STICKERS_PER_PACK,
                    StickerSpec.MAX_STICKERS_PER_PACK,
                ),
            )
        }

        lifecycleScope.launch {
            setBusy(true, getString(R.string.msg_converting, 0, batch.size))
            var imported = 0
            var failed = 0
            try {
                for ((index, uri) in batch.withIndex()) {
                    binding.busyLabel.text = getString(R.string.msg_converting, index + 1, batch.size)
                    val converted = runCatching {
                        withContext(Dispatchers.IO) { convertAndStore(currentPack.identifier, uri) }
                    }
                    if (converted.isSuccess) imported++ else failed++
                }
            } finally {
                setBusy(false)
            }

            if (failed > 0) {
                toast(resources.getQuantityString(R.plurals.msg_import_failed, failed, failed))
            }
            if (imported > 0) {
                toast(resources.getQuantityString(R.plurals.label_added, imported, imported))
                refreshPack()
            } else if (failed == 0) {
                toast(getString(R.string.msg_import_empty))
            }
        }
    }

    /**
     * Converts one picked Uri. [PackRepository] then harmonises the pack: an image that joins
     * an animated pack is stored as a 2-frame animation, and a video promotes the static
     * stickers already in the pack. WhatsApp refuses packs that mix both kinds.
     */
    private fun convertAndStore(identifier: String, uri: Uri) {
        val mimeType = contentResolver.getType(uri).orEmpty()
        if (mimeType.startsWith("video/")) {
            val animated = videoEncoder.encode(uri)
            repository.addSticker(
                identifier = identifier,
                webpBytes = animated.bytes,
                animated = true,
                durationMs = animated.durationMs,
            )
        } else {
            val bitmap = StickerBitmapOps.decodeSquareFromUri(this, uri)
            try {
                val webp = StickerBitmapOps.encodeStaticSticker(bitmap)
                repository.addSticker(identifier, webp, animated = false)
            } finally {
                bitmap.recycle()
            }
        }
    }

    private fun showStickerPreview(sticker: Sticker) {
        val currentPack = pack ?: return
        val previewBinding = DialogStickerPreviewBinding.inflate(layoutInflater)
        previewBinding.previewImage.setImageBitmap(
            ThumbnailLoader.load(
                repository.stickerFile(currentPack.identifier, sticker.fileName),
                sampleSize = 1,
            ),
        )
        previewBinding.previewInfo.text = if (sticker.animated) {
            getString(R.string.label_animated_info, sticker.durationMs)
        } else {
            getString(R.string.label_static_info, StickerValidator.kb(sticker.sizeBytes))
        }
        MaterialAlertDialogBuilder(this)
            .setView(previewBinding.root)
            .setPositiveButton(R.string.dialog_close, null)
            .show()
    }

    private fun confirmRemoveSticker(sticker: Sticker) {
        val currentPack = pack ?: return
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.dialog_remove_sticker_title)
            .setMessage(R.string.dialog_remove_sticker_message)
            .setPositiveButton(R.string.dialog_remove) { _, _ ->
                lifecycleScope.launch {
                    val updated = withContext(Dispatchers.IO) {
                        repository.deleteSticker(currentPack.identifier, sticker.fileName)
                    }
                    if (updated != null) {
                        pack = updated
                        render(updated)
                    }
                }
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    private fun validateCurrentPack() {
        val currentPack = pack ?: return
        lifecycleScope.launch {
            setBusy(true, getString(R.string.msg_validating))
            val report = withContext(Dispatchers.IO) { PackValidator.validate(repository, currentPack) }
            setBusy(false)
            showValidationReport(report)
        }
    }

    private fun addToWhatsApp() {
        val currentPack = pack ?: return
        if (currentPack.stickerCount < StickerSpec.MIN_STICKERS_PER_PACK) {
            toast(getString(R.string.msg_need_three))
            return
        }
        lifecycleScope.launch {
            setBusy(true, getString(R.string.msg_validating))
            val report = withContext(Dispatchers.IO) { PackValidator.validate(repository, currentPack) }
            setBusy(false)
            if (!report.valid) {
                showValidationReport(report)
                return@launch
            }
            val intent = WhatsAppIntents.resolveIntent(this@PackDetailActivity, currentPack)
                ?: return@launch
            try {
                addStickerPack.launch(intent)
            } catch (_: ActivityNotFoundException) {
                toast(getString(R.string.msg_whatsapp_missing))
            }
        }
    }

    /**
     * WhatsApp answers RESULT_CANCELED for a dismissed dialog and for a refused pack. A
     * refused pack also carries the reason in [StickerContract.EXTRA_VALIDATION_ERROR], which
     * is the only way to see what WhatsApp disliked, so it is shown in a dialog.
     */
    private fun onAddStickerPackResult(resultCode: Int, data: Intent?) {
        when (resultCode) {
            Activity.RESULT_OK -> toast(getString(R.string.msg_whatsapp_added))
            else -> {
                val validationError = data
                    ?.getStringExtra(StickerContract.EXTRA_VALIDATION_ERROR)
                    ?.takeIf { it.isNotBlank() }
                if (validationError != null) {
                    MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.dialog_whatsapp_error_title)
                        .setMessage(validationError)
                        .setPositiveButton(R.string.dialog_close, null)
                        .show()
                } else {
                    toast(getString(R.string.msg_whatsapp_cancelled))
                }
            }
        }
    }

    private fun showValidationReport(report: PackValidator.Report) {
        val message = if (report.valid) {
            getString(R.string.validation_ok)
        } else {
            buildString {
                append(
                    resources.getQuantityString(
                        R.plurals.validation_failed,
                        report.issues.size,
                        report.issues.size,
                    ),
                )
                report.issues.forEach { issue -> append("\n• ").append(issue) }
            }
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.validation_title)
            .setMessage(message)
            .setPositiveButton(R.string.dialog_close, null)
            .show()
    }

    private fun confirmDeletePack() {
        val currentPack = pack ?: return
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.dialog_delete_title)
            .setMessage(R.string.dialog_delete_message)
            .setPositiveButton(R.string.dialog_delete_confirm) { _, _ ->
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) { repository.deletePack(currentPack.identifier) }
                    toast(getString(R.string.msg_pack_deleted))
                    finish()
                }
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    private fun setBusy(isBusy: Boolean, label: String? = null) {
        busy = isBusy
        binding.busyIndicator.isVisible = isBusy
        binding.busyLabel.isVisible = isBusy
        binding.busyLabel.text = label.orEmpty()
        binding.buttonAddMedia.isEnabled = !isBusy &&
            (pack?.stickerCount ?: 0) < StickerSpec.MAX_STICKERS_PER_PACK
        binding.buttonAddToWhatsApp.isEnabled = !isBusy &&
            (pack?.stickerCount ?: 0) >= StickerSpec.MIN_STICKERS_PER_PACK
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    companion object {
        private const val EXTRA_PACK_ID = "com.aegisticker.app.extra.PACK_ID"

        fun intentFor(context: Context, identifier: String): Intent =
            Intent(context, PackDetailActivity::class.java)
                .putExtra(EXTRA_PACK_ID, identifier)
    }
}
