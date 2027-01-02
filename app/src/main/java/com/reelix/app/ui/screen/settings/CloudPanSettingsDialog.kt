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
import com.reelix.app.data.cloudpan.Cloud189TvClient
import com.reelix.app.data.cloudpan.CloudPanCredentialStore
import com.reelix.app.data.cloudpan.CloudPanDirEntry
import com.reelix.app.data.cloudpan.CloudPanKeys
import com.reelix.app.data.cloudpan.CloudPanProviderConfig
import com.reelix.app.data.cloudpan.CloudPanQrStatus
import com.reelix.app.data.cloudpan.CloudPanScanLimits
import com.reelix.app.data.cloudpan.QuarkUcClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Generic TV-friendly QR login & single-directory picker dialogs for:
 * - Quark (`quark_web`)
 * - UC (`uc_web`)
 * - Cloud189 TV (`cloud189_tv`)
 * Zero EditText / IME, 1-Back dismiss, high-contrast D-pad focus highlights.
 */
object CloudPanSettingsDialog {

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
        providerKey: String,
        onSuccess: () -> Unit,
    ) {
        val displayName = CloudPanKeys.displayName(providerKey)
        val store = CloudPanCredentialStore.create(context, providerKey)
        val quarkUcClient = CloudPanProviderConfig.forKey(providerKey)?.let { QuarkUcClient(it, store) }
        val cloud189Client = if (providerKey == CloudPanKeys.CLOUD189_TV) Cloud189TvClient(store) else null

        val statusView = TextView(context).apply {
            text = "正在获取 $displayName 二维码…"
            textSize = 15f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(16, 16, 16, 8)
        }
        val noticeView = TextView(context).apply {
            text = CloudPanKeys.riskNotice(providerKey)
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
            .setTitle("$displayName · 扫码登录")
            .setView(container)
            .setNeutralButton("刷新二维码", null)
            .setNegativeButton("取消") { d, _ ->
                pollJob?.cancel()
                d.dismiss()
            }
            .create()

        fun startPolling() {
            pollJob?.cancel()
            qrView.setImageBitmap(null)
            statusView.text = "正在获取 $displayName 二维码…"
            pollJob = scope.launch(Dispatchers.Main) {
                val sessionResult = when {
                    quarkUcClient != null -> quarkUcClient.startQrLogin()
                    cloud189Client != null -> cloud189Client.startQrLogin()
                    else -> Result.failure(IllegalArgumentException("不支持的网盘类型：$providerKey"))
                }
                val session = sessionResult.getOrElse { err ->
                    statusView.text = "获取二维码失败：${err.message.orEmpty()}"
                    return@launch
                }
                val bitmap = withContext(Dispatchers.Default) { renderQrBitmap(session.qrContent, 420) }
                qrView.setImageBitmap(bitmap)
                val appHint = when (providerKey) {
                    CloudPanKeys.QUARK_WEB -> "夸克 App"
                    CloudPanKeys.UC_WEB -> "UC 浏览器 App"
                    CloudPanKeys.CLOUD189_TV -> "天翼云盘 App"
                    else -> "手机 App"
                }
                statusView.text = "请使用 $appHint 扫码登录"

                val deadlineMs = System.currentTimeMillis() + CloudPanScanLimits.QR_TIMEOUT_MS
                while (isActive) {
                    if (System.currentTimeMillis() >= deadlineMs) {
                        statusView.text = "二维码已超时，请点击“刷新二维码”"
                        return@launch
                    }
                    delay(CloudPanScanLimits.QR_POLL_INTERVAL_MS)
                    val pollResult = when {
                        quarkUcClient != null -> quarkUcClient.pollQrStatus(session)
                        cloud189Client != null -> cloud189Client.pollQrStatus(session)
                        else -> Result.failure(IllegalStateException("不支持的网盘"))
                    }
                    val status = pollResult.getOrElse { err ->
                        statusView.text = "轮询异常：${err.message.orEmpty()}"
                        return@launch
                    }
                    when (status) {
                        CloudPanQrStatus.Waiting -> statusView.text = "等待 $appHint 扫码…"
                        CloudPanQrStatus.Scanned -> statusView.text = "已扫码，请在手机上确认登录"
                        is CloudPanQrStatus.Confirmed -> {
                            statusView.text = "已确认，正在保存加密凭证…"
                            val exResult = when {
                                quarkUcClient != null -> quarkUcClient.exchangeServiceTicket(status.credentialOrTicket)
                                cloud189Client != null -> cloud189Client.exchangeAccessToken(status.credentialOrTicket).map { }
                                else -> Result.failure(IllegalStateException("不支持的网盘"))
                            }
                            exResult.onSuccess {
                                Toast.makeText(context, "$displayName 登录成功，请选择扫描目录", Toast.LENGTH_SHORT).show()
                                dialog.dismiss()
                                onSuccess()
                            }.onFailure { err ->
                                statusView.text = "保存凭证失败：${err.message.orEmpty()}"
                            }
                            return@launch
                        }
                        CloudPanQrStatus.Expired -> {
                            statusView.text = "二维码已过期，请点击“刷新二维码”"
                            return@launch
                        }
                        is CloudPanQrStatus.Error -> {
                            statusView.text = "扫码错误：${status.message}"
                            return@launch
                        }
                    }
                }
            }
        }

        dialog.setOnShowListener {
            listOf(AlertDialog.BUTTON_NEUTRAL, AlertDialog.BUTTON_NEGATIVE).forEach { which ->
                dialog.getButton(which)?.apply {
                    background = focusDrawable(context, Color.parseColor("#2A303E"))
                    setTextColor(Color.WHITE)
                    isFocusable = true
                }
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { startPolling() }
            startPolling()
        }
        dialog.setOnDismissListener { pollJob?.cancel() }
        dialog.show()
    }

    fun showDirectoryPicker(
        context: Context,
        scope: CoroutineScope,
        providerKey: String,
        onSelected: (rootId: String, rootName: String) -> Unit,
    ) {
        val displayName = CloudPanKeys.displayName(providerKey)
        val store = CloudPanCredentialStore.create(context, providerKey)
        val quarkUcClient = CloudPanProviderConfig.forKey(providerKey)?.let { QuarkUcClient(it, store) }
        val cloud189Client = if (providerKey == CloudPanKeys.CLOUD189_TV) Cloud189TvClient(store) else null
        val defaultRootId = when (providerKey) {
            CloudPanKeys.CLOUD189_TV -> Cloud189TvClient.DEFAULT_PERSONAL_ROOT
            else -> "0"
        }

        val stack = ArrayDeque<Pair<String, String>>()
        stack.addLast(defaultRootId to "根目录")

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
            addView(
                scroll,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    (380 * context.resources.displayMetrics.density).toInt(),
                ),
            )
        }

        val dialog = AlertDialog.Builder(context)
            .setTitle("$displayName · 选择单个扫描目录")
            .setView(root)
            .setPositiveButton("选中当前目录") { _, _ ->
                val (id, name) = stack.last()
                if (id != defaultRootId) {
                    store.saveRootDir(id, name)
                    Toast.makeText(context, "已选定扫描目录：/$name", Toast.LENGTH_SHORT).show()
                    onSelected(id, name)
                } else {
                    Toast.makeText(context, "禁止扫描根目录，请先进入一个子文件夹", Toast.LENGTH_SHORT).show()
                }
            }
            .setNeutralButton("返回上级", null)
            .setNegativeButton("取消", null)
            .create()

        var loadJob: Job? = null
        fun loadCurrent() {
            val (id, name) = stack.last()
            statusText.text = "当前：/$name（正在加载子文件夹…）"
            listContainer.removeAllViews()
            loadJob?.cancel()
            loadJob = scope.launch(Dispatchers.Main) {
                val dirs = runCatching {
                    when {
                        quarkUcClient != null -> quarkUcClient.listDirectory(id).filter(CloudPanDirEntry::isDir)
                        cloud189Client != null -> cloud189Client.listDirectory(id).filter(CloudPanDirEntry::isDir)
                        else -> emptyList()
                    }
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
