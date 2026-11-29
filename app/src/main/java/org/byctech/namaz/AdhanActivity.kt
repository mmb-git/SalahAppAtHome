package org.byctech.namaz

import android.app.Activity
import android.content.Intent
import android.provider.OpenableColumns
import android.widget.Toast
import java.io.File
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Ezan ekranı: her vakit için sadece AÇIK / KAPALI. */
class AdhanActivity : Activity() {

    private val onColor = Color.parseColor("#2E7D32")
    private val offColor = Color.parseColor("#3A3A3A")
    private lateinit var soundLabel: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val settings = AppSettings(this)
        val state = settings.adhan.copyOf()

        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(24), dp(24), dp(24))
            setBackgroundColor(Color.parseColor("#111111"))
        }
        list.addView(TextView(this).apply {
            text = "🔔 Ezan"
            textSize = 30f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, dp(16))
        })

        for (i in Names.PRAYERS.indices) {
            if (i == 1) continue // Güneş vaktinde ezan okunmaz
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(10), 0, dp(10))
            }
            row.addView(TextView(this).apply {
                text = Names.PRAYERS[i]
                textSize = 28f
                setTextColor(Color.WHITE)
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

            val btn = Button(this).apply {
                textSize = 22f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                isAllCaps = false
            }
            fun paint() {
                btn.text = if (state[i]) "AÇIK" else "KAPALI"
                btn.background = GradientDrawable().apply {
                    setColor(if (state[i]) onColor else offColor)
                    cornerRadius = dp(12).toFloat()
                }
            }
            paint()
            btn.setOnClickListener {
                state[i] = !state[i]
                paint()
                settings.saveAdhan(state)
                AdhanScheduler.schedule(this)
            }
            row.addView(btn, LinearLayout.LayoutParams(dp(170), dp(64)))
            list.addView(row)
        }

        // Ezan sesi
        soundLabel = TextView(this).apply {
            textSize = 20f
            setTextColor(Color.parseColor("#BBBBBB"))
            setPadding(0, dp(28), 0, dp(10))
        }
        list.addView(soundLabel)
        val soundRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        soundRow.addView(bigButton("🎵 Sesi değiştir", Color.parseColor("#1E5A8C")) {
            val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "audio/*"
            }
            try {
                Kiosk.unpinForPicker(this)
                startActivityForResult(pick, REQ_SOUND)
            } catch (e: Exception) {
                Toast.makeText(this, "Dosya seçici açılamadı", Toast.LENGTH_SHORT).show()
            }
        }, LinearLayout.LayoutParams(0, dp(64), 1f).apply { marginEnd = dp(8) })
        soundRow.addView(bigButton("↺ Varsayılan", offColor) {
            AdhanService.customFile(this).delete()
            AppSettings(this).adhanName = ""
            updateSoundLabel()
        }, LinearLayout.LayoutParams(0, dp(64), 1f))
        list.addView(soundRow)
        updateSoundLabel()

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#111111"))
            addView(list)
        })
    }

    private fun bigButton(label: String, color: Int, onClick: () -> Unit) = Button(this).apply {
        text = label
        textSize = 18f
        isAllCaps = false
        setTextColor(Color.WHITE)
        background = GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(12).toFloat()
        }
        setOnClickListener { onClick() }
    }

    private fun updateSoundLabel() {
        val name = AppSettings(this).adhanName
        val custom = AdhanService.customFile(this).exists()
        soundLabel.text = "Ezan sesi: " + if (custom && name.isNotEmpty()) name else if (custom) "Kendi sesin" else "Varsayılan"
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode != REQ_SOUND || resultCode != RESULT_OK || uri == null) return
        var name = "Kendi sesin"
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0)?.let { name = it }
        }
        Thread {
            val ok = try {
                val tmp = File(filesDir, "ezan_custom.tmp")
                contentResolver.openInputStream(uri)!!.use { input -> tmp.outputStream().use { input.copyTo(it) } }
                tmp.renameTo(AdhanService.customFile(this))
            } catch (e: Exception) {
                false
            }
            runOnUiThread {
                if (ok) AppSettings(this).adhanName = name
                Toast.makeText(this, if (ok) "Ezan sesi değişti" else "Dosya kopyalanamadı", Toast.LENGTH_SHORT).show()
                updateSoundLabel()
            }
        }.start()
    }

    companion object {
        private const val REQ_SOUND = 5
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
