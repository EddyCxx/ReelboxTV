package com.reelix.app.ui.screen.settings

import android.app.AlertDialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.reelix.app.data.pan115.Pan115Client
import com.reelix.app.data.pan115.Pan115CredentialStore
import com.reelix.app.data.pan115.Pan115DirEntry
import com.reelix.app.data.pan115.Pan115ScanLimits
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * TV-friendly dialogs for 115 Web Direct (Test):
 * 1. QR login dialog (using `tv` login app by default, ZXing rendering, instant long-polling).
 * 2. Single-subdirectory picker with high-contrast D-pad focus highlights.
 */
object Pan115SettingsDialog {

    private fun focusDrawable(context: Context, normalColor: Int = Color.parseColor("#232834")): StateListDrawable {
        val radius = 8f * context.resources.displayMetrics.density
        val stroke = (2.5f * context.resources.displayMetrics.density).toInt().coerceAtLeast(2)
        val focused = GradientDrawable().apply {
            setColor(Color.parseColor("#2F4F8A"))
            setStroke(stroke, Color.parseColor("#FFD54F"))
            cornerRadius = radius
        }
        val normal = GradientDrawable().apply {
            setColor(normalColor)
            setStroke(1, Color.parseColor("#353C4A"))
            cornerRadius = radius
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), focused)
            addState(intArrayOf(android.R.attr.state_selected), focused)
            addState(intArrayOf(), normal)
        }
    }

    fun showQrLogin(
        context: Context,
        scope: CoroutineScope,
        onSuccess: () -> Unit,
    ) {
        val store = Pan115CredentialStore.create(context)
        val client = Pan115Client(store)
        val statusView = TextView(context).apply {
            text = "正在获取 115 登录二维码…"
            textSize = 15f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(16, 16, 16, 8)
        }
        val noticeView = TextView(context).apply {
            text = Pan115ScanLimits.RISK_NOTICE
            textSize = 12f
            setTextColor(Color.parseColor("#FFB74D"))
            gravity = Gravity.CENTER
            setPadding(16, 0, 16, 16)
        }
        val qrView = ImageView(context).apply {
            val size = (260 * context.resources.displayMetrics.density).toInt()
            layoutParams = LinearLayout.LayoutParams(size, size).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
            setBackgroundColor(Color.WHITE)
        }
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(32, 24, 32, 24)
            setBackgroundColor(Color.parseColor("#1A1D24"))
            addView(noticeView)
            addView(qrView)
            addView(statusView)
        }

        var pollJob: Job? = null
        val dialog = AlertDialog.Builder(context)
            .setTitle(Pan115ScanLimits.DISPLAY_NAME)
            .setView(container)
            .setNegativeButton("取消") { d, _ ->
                pollJob?.cancel()
                d.dismiss()
            }
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.apply {
                background = focusDrawable(context, Color.parseColor("#2A303E"))
                setTextColor(Color.WHITE)
            }
        }
        dialog.setOnDismissListener { pollJob?.cancel() }
        dialog.show()

        pollJob = scope.launch(Dispatchers.Main) {
            val session = client.startQrLogin().getOrElse { err ->
                statusView.text = "获取二维码失败：${err.message.orEmpty()}"
                return@launch
            }
            val bitmap = withContext(Dispatchers.Default) { renderQrBitmap(session.qrcodeContent, 420) }
            qrView.setImageBitmap(bitmap)
            statusView.text = "请使用 115 手机 App 扫码登录"

            while (isActive) {
                val status = client.pollQrStatus(session).getOrElse { err ->
                    statusView.text = "轮询失败：${err.message.orEmpty()}"
                    return@launch
                }
                when {
                    status.isWaiting -> {
                        statusView.text = "等待扫码…"
                        delay(800L)
                    }
                    status.isScanned -> {
                        statusView.text = "已扫码，请在手机上确认登录"
                        // Immediately issue the next long-poll after confirmation starts.
                        delay(150L)
                    }
                    status.isAllowed -> {
                        statusView.text = "已确认，正在保存登录凭证…"
                        client.exchangeQrLogin(session).onSuccess {
                            Toast.makeText(context, "115 登录成功，请选择扫描目录", Toast.LENGTH_SHORT).show()
                            dialog.dismiss()
                            onSuccess()
                        }.onFailure { err ->
                            statusView.text = "登录失败：${err.message.orEmpty()}"
                        }
                        return@launch
                    }
                    status.isExpired -> {
                        statusView.text = "二维码已过期，请关闭后重试"
                        return@launch
                    }
                    status.isCanceled -> {
                        statusView.text = "已取消登录"
                        return@launch
                    }
                }
            }
        }
    }

    fun showDirectoryPicker(
        context: Context,
        scope: CoroutineScope,
        onSelected: (cid: String, name: String) -> Unit,
    ) {
        val store = Pan115CredentialStore.create(context)
        val client = Pan115Client(store)
        val stack = ArrayDeque<Pair<String, String>>()
        stack.addLast("0" to "根目录")

        val listContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 16, 24, 16)
        }
        val scroll = ScrollView(context).apply { addView(listContainer) }
        val statusText = TextView(context).apply {
            textSize = 14f
            setTextColor(Color.parseColor("#B0BEC5"))
            setPadding(24, 16, 24, 8)
        }
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#1A1D24"))
            addView(statusText)
            addView(scroll, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (380 * context.resources.displayMetrics.density).toInt(),
            ))
        }

        val dialog = AlertDialog.Builder(context)
            .setTitle("选择单个扫描目录（禁止扫根目录）")
            .setView(root)
            .setPositiveButton("选中当前目录") { _, _ ->
                val (cid, name) = stack.last()
                if (cid != "0") {
                    store.saveRootDir(cid, name)
                    Toast.makeText(context, "已选定扫描目录：/$name", Toast.LENGTH_SHORT).show()
                    onSelected(cid, name)
                } else {
                    Toast.makeText(context, "禁止扫描根目录，请先进入一个子文件夹", Toast.LENGTH_SHORT).show()
                }
            }
            .setNeutralButton("返回上级", null)
            .setNegativeButton("取消", null)
            .create()

        var loadJob: Job? = null
        fun loadCurrent() {
            val (cid, name) = stack.last()
            statusText.text = "当前：/$name（正在加载子文件夹…）"
            listContainer.removeAllViews()
            loadJob?.cancel()
            loadJob = scope.launch(Dispatchers.Main) {
                val dirs = runCatching {
                    client.listDirectory(cid).filter(Pan115DirEntry::isDir)
                }.getOrElse { err ->
                    statusText.text = "加载失败：${err.message.orEmpty()}"
                    return@launch
                }
                statusText.text = "当前：/$name（共 ${dirs.size} 个子文件夹，方向键选择后点“选中当前目录”）"
                var firstItem: TextView? = null
                val itemMargin = (6 * context.resources.displayMetrics.density).toInt()
                for (dir in dirs) {
                    val item = TextView(context).apply {
                        text = "📁 ${dir.name}"
                        textSize = 16f
                        setTextColor(Color.WHITE)
                        setPadding(24, 20, 24, 20)
                        background = focusDrawable(context)
                        isFocusable = true
                        isFocusableInTouchMode = true
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                        ).apply { bottomMargin = itemMargin }
                        setOnClickListener {
                            stack.addLast(dir.id to dir.name)
                            loadCurrent()
                        }
                    }
                    if (firstItem == null) firstItem = item
                    listContainer.addView(item)
                }
                (firstItem ?: dialog.getButton(AlertDialog.BUTTON_POSITIVE))?.post {
                    (firstItem ?: dialog.getButton(AlertDialog.BUTTON_POSITIVE))?.requestFocus()
                }
            }
        }

        dialog.setOnShowListener {
            listOf(
                AlertDialog.BUTTON_POSITIVE,
                AlertDialog.BUTTON_NEUTRAL,
                AlertDialog.BUTTON_NEGATIVE,
            ).forEach { which ->
                dialog.getButton(which)?.apply {
                    background = focusDrawable(context, Color.parseColor("#2A303E"))
                    setTextColor(Color.WHITE)
                    isFocusable = true
                }
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                if (stack.size > 1) {
                    stack.removeLast()
                    loadCurrent()
                }
            }
            loadCurrent()
        }
        dialog.setOnDismissListener { loadJob?.cancel() }
        dialog.show()
    }

    private fun renderQrBitmap(content: String, size: Int): Bitmap {
        val hints = mapOf(EncodeHintType.MARGIN to 1)
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size, hints)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        for (x in 0 until size) {
            for (y in 0 until size) {
                bmp.setPixel(x, y, if (matrix[x, y]) Color.BLACK else Color.WHITE)
            }
        }
        return bmp
    }
}
