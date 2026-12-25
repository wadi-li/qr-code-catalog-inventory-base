package ru.vdl.catalog

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.PopupMenu
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import ru.vdl.catalog.databinding.ActivityMainBinding
import ru.vdl.catalog.databinding.ItemRowBinding
import java.io.File
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    private lateinit var b: ActivityMainBinding
    private lateinit var db: Db
    private lateinit var prefs: Prefs
    private val adapter = ItemAdapter()
    private var filterType = ""
    private var filterGroup = ""

    private val editLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { reload() }

    private val scanLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val code = res.data?.getStringExtra(ScannerActivity.EXTRA_CODE)?.trim().orEmpty()
            if (code.isNotEmpty()) openEditor(0, code)
        }
    }

    private val importLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) doImport(uri)
    }

    private val exportCsvLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) {
            try {
                contentResolver.openOutputStream(uri)?.use { it.write(Archive.csv(db.all()).toByteArray(Charsets.UTF_8)) }
                toast(tr(R.string.ui_a2a73c9d4d56))
            } catch (e: Exception) { toast(tr(R.string.ui_1d59ac28af84, e.message)) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        prefs.applyTheme()
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)
        db = Db.get(this)

        b.list.layoutManager = LinearLayoutManager(this)
        b.list.adapter = adapter

        b.searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, c: Int, d: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, c: Int, d: Int) {}
            override fun afterTextChanged(s: Editable?) = reload()
        })

        b.fabAdd.setOnClickListener { openEditor(0, "") }
        b.fabScan.setOnClickListener { scanLauncher.launch(Intent(this, ScannerActivity::class.java)) }
        b.typeFilter.setOnClickListener { pickFilter(true) }
        b.groupFilter.setOnClickListener { pickFilter(false) }
        b.sortBtn.setOnClickListener { pickSort() }

        b.toolbar.menu.add(getString(R.string.language_label)).setOnMenuItemClickListener {
            val tags = arrayOf("ru", "en", "fr", "es")
            val names = arrayOf("Русский", "English", "Français", "Español")
            AlertDialog.Builder(this).setTitle(R.string.language_label)
                .setItems(names) { _, index ->
                    androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(
                        androidx.core.os.LocaleListCompat.forLanguageTags(tags[index])
                    )
                }.show()
            true
        }
        val donationItem = b.toolbar.menu.add(tr(R.string.ui_3b024cce3b59))
        donationItem.setOnMenuItemClickListener { showDonation(); true }
        b.toolbar.setOnMenuItemClickListener { mi ->
            when (mi.itemId) {
                R.id.mTheme -> { pickTheme(); true }
                R.id.mArchiveNow -> { archiveNow(false); true }
                R.id.mSendNow -> { archiveNow(true); true }
                R.id.mShare -> { shareArchive(); true }
                R.id.mExportCsv -> { exportCsvLauncher.launch("catalog-${Fmt.stamp()}.csv"); true }
                R.id.mImport -> { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")); true }
                R.id.mSettings -> { startActivity(Intent(this, SettingsActivity::class.java)); true }
                else -> false
            }
        }
        reload()
    }

    private fun showDonation() {
        val content = android.webkit.WebView(this)
        val dialog = androidx.appcompat.app.AlertDialog.Builder(this)
            .setView(content).setPositiveButton(tr(R.string.ui_a7a4033657e8), null).create()
        dialog.setOnDismissListener {
            (content.parent as? android.view.ViewGroup)?.removeView(content)
            content.destroy()
        }
        val language = resources.configuration.locales[0].language
        val suffix = if (language in listOf("en", "fr", "es")) "-$language" else ""
        content.loadUrl("file:///android_asset/wadi-donation$suffix.html")
        dialog.show()
    }

    override fun onResume() { super.onResume(); reload() }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun openEditor(id: Long, code: String) {
        editLauncher.launch(Intent(this, EditActivity::class.java).apply {
            putExtra(EditActivity.EXTRA_ID, id)
            putExtra(EditActivity.EXTRA_CODE, code)
        })
    }

    private fun reload() {
        val q = b.searchInput.text?.toString().orEmpty()
        val items = db.search(q, filterType, filterGroup, prefs.sortMode)
        adapter.submit(items)
        val total = db.count()
        b.countLine.text = if (items.size == total) tr(R.string.ui_9b88714d4328, total) else tr(R.string.ui_e03b6b335946, items.size, total)
        b.typeFilter.text = if (filterType.isBlank()) tr(R.string.ui_e756fd37994c) else tr(R.string.ui_51613c5e9f8d, filterType)
        b.groupFilter.text = if (filterGroup.isBlank()) tr(R.string.ui_52fa085382e1) else tr(R.string.ui_d579afbf9e77, filterGroup)
        b.emptyIllustration.visibility = if (total == 0) View.VISIBLE else View.GONE
        val empty = items.isEmpty()
        b.emptyView.visibility = if (empty) View.VISIBLE else View.GONE
        b.list.visibility = if (empty) View.GONE else View.VISIBLE
        b.emptyView.text = if (total == 0)
            tr(R.string.ui_0e3d0be95dbd)
        else tr(R.string.ui_c6dae0f3a7e1)
    }

    private fun pickFilter(isType: Boolean) {
        val values = db.distinct(if (isType) "type" else "grp")
        val anchor = if (isType) b.typeFilter else b.groupFilter
        val menu = PopupMenu(this, anchor)
        menu.menu.add(0, 0, 0, if (isType) tr(R.string.ui_19161353d3bf) else tr(R.string.ui_d71b0c68713c))
        values.forEachIndexed { i, v -> menu.menu.add(0, i + 1, i + 1, v) }
        menu.setOnMenuItemClickListener { mi ->
            val v = if (mi.itemId == 0) "" else values[mi.itemId - 1]
            if (isType) { filterType = v; filterGroup = "" } else filterGroup = v
            reload(); true
        }
        menu.show()
    }

    private fun pickSort() {
        val labels = listOf(tr(R.string.ui_3a4bd7004eeb) to "date", tr(R.string.ui_4e9cb648b348) to "code", tr(R.string.ui_ca87c2180268) to "name", tr(R.string.ui_cf5a862ecddb) to "path")
        val menu = PopupMenu(this, b.sortBtn)
        labels.forEachIndexed { i, p -> menu.menu.add(0, i, i, p.first) }
        menu.setOnMenuItemClickListener { mi -> prefs.sortMode = labels[mi.itemId].second; reload(); true }
        menu.show()
    }

    private fun pickTheme() {
        val opts = arrayOf(tr(R.string.ui_3501f79e8c68), tr(R.string.ui_f0cd3a603372), tr(R.string.ui_1eecfcaa7bdb))
        val keys = arrayOf("system", "light", "dark")
        AlertDialog.Builder(this)
            .setTitle(tr(R.string.ui_be8dc4f53d3f))
            .setSingleChoiceItems(opts, keys.indexOf(prefs.theme).coerceAtLeast(0)) { d, which ->
                prefs.theme = keys[which]; prefs.applyTheme(); d.dismiss()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun archiveNow(withEmail: Boolean) {
        toast(if (withEmail) tr(R.string.ui_10ecc848ee59) else tr(R.string.ui_4cc4343a6b2e))
        thread {
            try {
                val f = Archive.build(this)
                var msg = tr(R.string.ui_51f4490db072, f.name, f.length() / 1024)
                if (withEmail) {
                    Archive.sendByEmail(this, f)
                    msg += tr(R.string.ui_60ac7a960eba, prefs.mailTo)
                }
                prefs.lastArchiveAt = System.currentTimeMillis()
                prefs.lastArchiveInfo = msg.replace("\n", ", ")
                runOnUiThread { toast(msg) }
            } catch (e: Exception) {
                runOnUiThread { toast(tr(R.string.ui_1d59ac28af84, e.message)) }
            }
        }
    }

    /** Резервный путь отправки: системное меню «Поделиться» (почта, мессенджер, диск). */
    private fun shareArchive() {
        thread {
            try {
                val f = Archive.build(this)
                val uri = FileProvider.getUriForFile(this, "$packageName.files", f)
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "application/zip"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, tr(R.string.ui_402a2cf24507, Fmt.human(System.currentTimeMillis())))
                    putExtra(Intent.EXTRA_TEXT, tr(R.string.ui_faad90a81c55, db.count()))
                    if (prefs.mailTo.isNotBlank()) putExtra(Intent.EXTRA_EMAIL, arrayOf(prefs.mailTo))
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                runOnUiThread { startActivity(Intent.createChooser(intent, tr(R.string.ui_1d3cc2513baf))) }
            } catch (e: Exception) {
                runOnUiThread { toast(tr(R.string.ui_1d59ac28af84, e.message)) }
            }
        }
    }

    private fun doImport(uri: Uri) {
        try {
            val text = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: return
            val items = Archive.parse(text)
            if (items.isEmpty()) { toast(tr(R.string.ui_20f5bb021a56)); return }
            AlertDialog.Builder(this)
                .setTitle(tr(R.string.ui_6ff0c6010677))
                .setMessage(tr(R.string.ui_ada8b16c8250, items.size, db.count()) +
                        tr(R.string.ui_a0fc43420374) +
                        tr(R.string.ui_140778382070))
                .setPositiveButton(tr(R.string.ui_8f27f05ca87a)) { _, _ ->
                    toast(tr(R.string.ui_4bf0a90320b3, db.import(items, false))); reload()
                }
                .setNeutralButton(tr(R.string.ui_c20163fda193)) { _, _ ->
                    toast(tr(R.string.ui_1ec8bc3959fa, db.import(items, true))); reload()
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        } catch (e: Exception) { toast(tr(R.string.ui_9f8116a8d34b, e.message)) }
    }

    // ---------- список ----------

    inner class ItemAdapter : RecyclerView.Adapter<ItemAdapter.VH>() {
        private var data: List<Item> = emptyList()

        fun submit(items: List<Item>) { data = items; notifyDataSetChanged() }

        inner class VH(val v: ItemRowBinding) : RecyclerView.ViewHolder(v.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            VH(ItemRowBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun getItemCount() = data.size

        override fun onBindViewHolder(h: VH, pos: Int) {
            val it = data[pos]
            h.v.rowCode.text = it.code
            h.v.rowName.text = it.name.ifBlank { tr(R.string.ui_f219a3639ba5) }
            h.v.rowPath.text = listOf(it.type, it.group, it.subgroup).filter { s -> s.isNotBlank() }
                .joinToString(" › ").ifBlank { tr(R.string.ui_cc1ee7c7d09c) }
            h.v.rowComment.visibility = if (it.comment.isBlank()) View.GONE else View.VISIBLE
            h.v.rowComment.text = it.comment
            h.v.rowDate.text = Fmt.human(it.createdAt)
            h.v.root.setOnClickListener { _ -> openEditor(it.id, "") }
            h.v.root.setOnLongClickListener { _ ->
                AlertDialog.Builder(this@MainActivity)
                    .setTitle(it.code)
                    .setItems(arrayOf(tr(R.string.ui_b8b151d41743), tr(R.string.ui_fbec5a421d3e), tr(R.string.ui_be99b1361201))) { _, which ->
                        when (which) {
                            0 -> openEditor(it.id, "")
                            1 -> {
                                val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                cm.setPrimaryClip(android.content.ClipData.newPlainText("code", it.code))
                                toast(tr(R.string.ui_f2fd139eb7c9))
                            }
                            2 -> {
                                db.delete(it.id); reload(); toast(tr(R.string.ui_abe1c977b5fa))
                            }
                        }
                    }.show()
                true
            }
        }
    }
}
