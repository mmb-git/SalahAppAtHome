package org.byctech.namaz

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.Toast
import java.io.File

/** Kalemle (ya da parmakla) not yazma ekranı. Not, namaz ekranında "Not" öğesinde görünür. */
class NoteActivity : Activity() {

    private lateinit var board: DrawView
    private val colors = listOf("#FFFFFF", "#D4AF37", "#FF5252", "#4CAF50", "#42A5F5", "#000000")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val d = resources.displayMetrics.density
        board = DrawView(this, noteFile(this))

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((6 * d).toInt(), (4 * d).toInt(), (6 * d).toInt(), (4 * d).toInt())
        }
        for (c in colors) {
            bar.addView(View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor(c))
                    setStroke((2 * d).toInt(), Color.GRAY)
                }
                setOnClickListener { board.eraser = false; board.color = Color.parseColor(c) }
            }, LinearLayout.LayoutParams((40 * d).toInt(), (40 * d).toInt()).apply { marginEnd = (8 * d).toInt() })
        }
        bar.addView(btn("İnce") { board.eraser = false; board.strokeW = 4f * d })
        bar.addView(btn("Orta") { board.eraser = false; board.strokeW = 8f * d })
        bar.addView(btn("Kalın") { board.eraser = false; board.strokeW = 16f * d })
        bar.addView(btn("🧽 Silgi") { board.eraser = true })
        bar.addView(btn("↶ Geri al") { board.undo() })
        bar.addView(btn("🗑 Temizle") { board.clearAll() })
        bar.addView(btn("✖ Kapat") { finish() })

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#1E1E1E"))
        }
        root.addView(HorizontalScrollView(this).apply { addView(bar) })
        root.addView(board, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
    }

    private fun btn(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 16f
        setOnClickListener { onClick() }
    }

    /** Not her çıkışta kendiliğinden kaydedilir (Kapat, geri tuşu, ana ekran) */
    override fun onPause() {
        super.onPause()
        if (!board.dirty) return
        try {
            board.save()
            AppSettings(this).bumpVersion()
            Toast.makeText(this, "Not kaydedildi", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Kaydedilemedi: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    companion object {
        fun noteFile(c: Context) = File(c.filesDir, "note.png")
    }
}

/** Saydam zemin üstüne çizim. Saydam kalan yerlerde namaz ekranının arka planı görünür. */
@SuppressLint("ViewConstructor")
class DrawView(context: Context, private val file: File) : View(context) {

    var color = Color.WHITE
    var strokeW = 8f * context.resources.displayMetrics.density
    var eraser = false
    var dirty = false
        private set

    private var bmp: Bitmap? = null
    private var cv: Canvas? = null
    private val undoStack = ArrayDeque<Bitmap>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val checker = Paint().apply { color = Color.parseColor("#2A2A2A") }
    private var lastX = 0f
    private var lastY = 0f

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val old = bmp
        if (old != null) {
            c.drawBitmap(old, null, Rect(0, 0, w, h), null)
        } else if (file.exists()) {
            BitmapFactory.decodeFile(file.path)?.let { saved ->
                // Kaydedilmiş notu oranını bozmadan ortala
                val s = minOf(w / saved.width.toFloat(), h / saved.height.toFloat())
                val dw = (saved.width * s).toInt()
                val dh = (saved.height * s).toInt()
                val l = (w - dw) / 2
                val t = (h - dh) / 2
                c.drawBitmap(saved, null, Rect(l, t, l + dw, t + dh), null)
            }
        }
        bmp = b
        cv = c
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawRect(0f, 0f, getWidth().toFloat(), getHeight().toFloat(), checker)
        bmp?.let { canvas.drawBitmap(it, 0f, 0f, null) }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val c = cv ?: return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dirty = true
                pushUndo()
                lastX = e.x
                lastY = e.y
                drawSeg(c, e.x, e.y, e.x + 0.1f, e.y + 0.1f, e)
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until e.historySize) {
                    val hx = e.getHistoricalX(i)
                    val hy = e.getHistoricalY(i)
                    drawSeg(c, lastX, lastY, hx, hy, e)
                    lastX = hx
                    lastY = hy
                }
                drawSeg(c, lastX, lastY, e.x, e.y, e)
                lastX = e.x
                lastY = e.y
            }
        }
        invalidate()
        return true
    }

    private fun drawSeg(c: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, e: MotionEvent) {
        val stylus = e.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS
        val pressure = if (stylus) (e.pressure * 1.5f).coerceIn(0.4f, 1.6f) else 1f
        if (eraser) {
            paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
            paint.strokeWidth = strokeW * 3f
        } else {
            paint.xfermode = null
            paint.color = color
            paint.strokeWidth = strokeW * pressure
        }
        c.drawLine(x1, y1, x2, y2, paint)
    }

    private fun pushUndo() {
        val b = bmp ?: return
        undoStack.addLast(b.copy(Bitmap.Config.ARGB_8888, true))
        while (undoStack.size > 8) undoStack.removeFirst()
    }

    fun undo() {
        val prev = undoStack.removeLastOrNull() ?: return
        dirty = true
        bmp = prev
        cv = Canvas(prev)
        invalidate()
    }

    fun clearAll() {
        dirty = true
        pushUndo()
        bmp?.eraseColor(Color.TRANSPARENT)
        invalidate()
    }

    fun save() {
        val b = bmp ?: return
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        if (!tmp.renameTo(file)) {
            tmp.copyTo(file, overwrite = true)
            tmp.delete()
        }
        dirty = false
    }
}
