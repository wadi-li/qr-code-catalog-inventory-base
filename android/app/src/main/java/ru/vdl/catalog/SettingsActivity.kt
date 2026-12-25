package ru.vdl.catalog

import android.content.Intent
import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import ru.vdl.catalog.databinding.ActivitySettingsBinding
import kotlin.concurrent.thread

class SettingsActivity : AppCompatActivity() {

    private lateinit var b: ActivitySettingsBinding
    private lateinit var p: Prefs

    private val periods = listOf(
        tr(R.string.ui_20494f41aba3) to 0,
        tr(R.string.ui_d0e36808e3fc) to 1,
        tr(R.string.ui_33df1ba8b70f) to 6,
        tr(R.string.ui_c76b1a279226) to 12,
        tr(R.string.ui_81f4c3615e6f) to 24,
        tr(R.string.ui_b7ec66ada1ca) to 72,
        tr(R.string.ui_375871550ab5) to 168,
        tr(R.string.ui_0d4e532fe380) to 336,
        tr(R.string.ui_e204049106e4) to 720
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        p = Prefs(this)
        p.applyTheme()
        b = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(b.root)
        b.toolbar.setNavigationOnClickListener { finish() }

        b.periodInput.setAdapter(ArrayAdapter(this, android.R.layout.simple_list_item_1, periods.map { it.first }))
        b.periodInput.setOnItemClickListener { _, _, pos, _ -> b.customHours.setText(periods[pos].second.toString()) }

        when (p.theme) {
            "light" -> b.themeLight.isChecked = true
            "dark" -> b.themeDark.isChecked = true
            else -> b.themeSystem.isChecked = true
        }
        b.themeGroup.setOnCheckedChangeListener { _, id ->
            p.theme = when (id) {
                R.id.themeLight -> "light"
                R.id.themeDark -> "dark"
                else -> "system"
            }
            p.applyTheme()
        }

        b.customHours.setText(p.periodHours.toString())
        b.periodInput.setText(periods.firstOrNull { it.second == p.periodHours }?.first ?: tr(R.string.ui_b26ae6516c28), false)
        b.keepInput.setText(p.keepArchives.toString())
        b.emailSwitch.isChecked = p.emailEnabled
        b.hostInput.setText(p.smtpHost)
        b.portInput.setText(p.smtpPort.toString())
        b.sslSwitch.isChecked = p.smtpSsl
        b.userInput.setText(p.smtpUser)
        b.passInput.setText(p.smtpPass)
        b.fromInput.setText(p.mailFrom)
        b.toInput.setText(p.mailTo)
        b.sslSwitch.setOnCheckedChangeListener { _, on ->
            b.sslSwitch.text = if (on) "SSL (465)" else "STARTTLS (587)"
            val port = b.portInput.text.toString().toIntOrNull()
            if (port == null || port == 465 || port == 587) b.portInput.setText(if (on) "465" else "587")
        }
        b.sslSwitch.text = if (p.smtpSsl) "SSL (465)" else "STARTTLS (587)"

        b.saveBtn.setOnClickListener { save(true) }
        b.testBtn.setOnClickListener { save(false); sendNow() }
        b.shareBtn.setOnClickListener { share() }
        updateStatus()
    }

    private fun save(notify: Boolean) {
        p.periodHours = (b.customHours.text.toString().toIntOrNull() ?: 0).coerceIn(0, 8760)
        p.keepArchives = (b.keepInput.text.toString().toIntOrNull() ?: 10).coerceIn(1, 200)
        p.emailEnabled = b.emailSwitch.isChecked
        p.smtpHost = b.hostInput.text.toString()
        p.smtpPort = b.portInput.text.toString().toIntOrNull() ?: 465
        p.smtpSsl = b.sslSwitch.isChecked
        p.smtpUser = b.userInput.text.toString()
        p.smtpPass = b.passInput.text.toString()
        p.mailFrom = b.fromInput.text.toString()
        p.mailTo = b.toInput.text.toString()
        b.customHours.setText(p.periodHours.toString())
        b.periodInput.setText(periods.firstOrNull { it.second == p.periodHours }?.first ?: tr(R.string.ui_98717c26516d, p.periodHours), false)
        ArchiveWorker.reschedule(this)
        Archive.prune(this)
        if (notify) Toast.makeText(this, tr(R.string.ui_babdb58139be), Toast.LENGTH_SHORT).show()
        updateStatus()
    }

    private fun updateStatus() {
        val n = Db.get(this).count()
        val period = if (p.periodHours <= 0) tr(R.string.ui_831230d885e3) else tr(R.string.ui_4947ff771ebd, p.periodHours)
        val last = if (p.lastArchiveAt > 0) tr(R.string.ui_1bbaaa4f3f03, Fmt.human(p.lastArchiveAt), p.lastArchiveInfo) else tr(R.string.ui_e164cfe7168e)
        val files = Archive.dir(this).listFiles()?.size ?: 0
        b.statusLine.text = tr(R.string.ui_3e3dfc686107, n, period, files, last)
    }

    private fun sendNow() {
        Toast.makeText(this, tr(R.string.ui_4cc4343a6b2e), Toast.LENGTH_SHORT).show()
        thread {
            try {
                val f = Archive.build(this)
                var msg = tr(R.string.ui_1cabfca65b84, f.name)
                if (p.smtpConfigured) { Archive.sendByEmail(this, f); msg += tr(R.string.ui_4d7d8a2a36ee, p.mailTo) }
                else msg += tr(R.string.ui_0269fc2121af)
                p.lastArchiveAt = System.currentTimeMillis()
                p.lastArchiveInfo = msg.replace("\n", ", ")
                runOnUiThread { Toast.makeText(this, msg, Toast.LENGTH_LONG).show(); updateStatus() }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this, tr(R.string.ui_1d59ac28af84, e.message), Toast.LENGTH_LONG).show() }
            }
        }
    }

    private fun share() {
        thread {
            try {
                val f = Archive.build(this)
                val uri = FileProvider.getUriForFile(this, "$packageName.files", f)
                val i = Intent(Intent.ACTION_SEND).apply {
                    type = "application/zip"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, tr(R.string.ui_402a2cf24507, Fmt.human(System.currentTimeMillis())))
                    if (p.mailTo.isNotBlank()) putExtra(Intent.EXTRA_EMAIL, arrayOf(p.mailTo))
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                runOnUiThread { startActivity(Intent.createChooser(i, tr(R.string.ui_1d3cc2513baf))) }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this, tr(R.string.ui_1d59ac28af84, e.message), Toast.LENGTH_LONG).show() }
            }
        }
    }
}
