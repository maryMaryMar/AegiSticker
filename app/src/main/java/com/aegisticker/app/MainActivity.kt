package com.aegisticker.app

import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.aegisticker.app.data.PackRepository
import com.aegisticker.app.data.StickerPack
import com.aegisticker.app.databinding.ActivityMainBinding
import com.aegisticker.app.databinding.DialogPackNameBinding
import com.aegisticker.app.media.SamplePackFactory
import com.aegisticker.app.ui.PackListAdapter
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Entry screen: lists the local packs, creates new ones and builds the demo pack. */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var repository: PackRepository
    private lateinit var adapter: PackListAdapter
    private var busy: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)

        repository = PackRepository(this)
        adapter = PackListAdapter(repository) { pack -> openPack(pack) }
        binding.packList.layoutManager = LinearLayoutManager(this)
        binding.packList.adapter = adapter

        binding.buttonNewPack.setOnClickListener { promptForPackName() }
        binding.buttonSamplePack.setOnClickListener { generateSamplePack() }
    }

    override fun onResume() {
        super.onResume()
        refreshPacks()
    }

    private fun refreshPacks() {
        lifecycleScope.launch {
            val packs = withContext(Dispatchers.IO) { repository.listPacks() }
            adapter.submitList(packs)
            binding.emptyState.isVisible = packs.isEmpty()
        }
    }

    private fun promptForPackName() {
        if (busy) return
        val dialogBinding = DialogPackNameBinding.inflate(layoutInflater)
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.dialog_new_pack_title)
            .setView(dialogBinding.root)
            .setPositiveButton(R.string.dialog_create, null)
            .setNegativeButton(R.string.dialog_cancel, null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = dialogBinding.nameInput.text?.toString().orEmpty().trim()
                if (name.isEmpty()) {
                    dialogBinding.nameInputLayout.error = getString(R.string.msg_name_required)
                    return@setOnClickListener
                }
                dialog.dismiss()
                createPack(name)
            }
        }
        dialog.show()
        dialogBinding.nameInput.requestFocus()
    }

    private fun createPack(name: String) {
        setBusy(true, getString(R.string.msg_creating_pack))
        lifecycleScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) { repository.createPack(name) }
            }
            setBusy(false)
            result.onSuccess { pack ->
                toast(getString(R.string.msg_pack_created))
                openPack(pack)
            }.onFailure { failure ->
                toast(failure.message ?: getString(R.string.msg_reload_failed))
            }
        }
    }

    private fun generateSamplePack() {
        if (busy) return
        setBusy(true, getString(R.string.msg_generating))
        lifecycleScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) { SamplePackFactory.create(repository) }
            }
            setBusy(false)
            result.onSuccess { pack -> openPack(pack) }
                .onFailure { failure ->
                    toast(failure.message ?: getString(R.string.msg_reload_failed))
                }
        }
    }

    private fun openPack(pack: StickerPack) {
        startActivity(PackDetailActivity.intentFor(this, pack.identifier))
    }

    private fun setBusy(isBusy: Boolean, label: String? = null) {
        busy = isBusy
        binding.busyIndicator.isVisible = isBusy
        binding.busyLabel.isVisible = isBusy
        binding.busyLabel.text = label.orEmpty()
        binding.buttonNewPack.isEnabled = !isBusy
        binding.buttonSamplePack.isEnabled = !isBusy
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }
}
