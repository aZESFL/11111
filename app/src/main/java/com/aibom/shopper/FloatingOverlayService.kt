package com.aibom.shopper

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat

class FloatingOverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var store: ProjectStore
    private var floatingView: View? = null
    private var items: List<String> = emptyList()
    private var projectName: String = ""
    private var currentIndex: Int = 0

    companion object {
        private const val CHANNEL_ID = "ai_bom_floating_channel"
        private const val NOTIFICATION_ID = 1001
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        store = ProjectStore(this)
        startForegroundSafe()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        loadActiveProjectData()
        if (items.isEmpty()) {
            Toast.makeText(this, "当前清单为空，请先粘贴零件清单", Toast.LENGTH_SHORT).show()
            stopSelf()
            return START_NOT_STICKY
        }

        if (floatingView == null) {
            showFloatingWindow()
        } else {
            refreshFloatingUi()
        }
        return START_STICKY
    }

    private fun loadActiveProjectData() {
        val proj = store.getActiveProject()
        projectName = proj.name
        items = BomParser.parse(proj.rawText)
        currentIndex = proj.currentIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
    }

    private fun startForegroundSafe() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "悬浮搜货条运行中",
                NotificationManager.IMPORTANCE_LOW
            )
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }

        val openIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("AI 零件搜货助手运行中")
            .setContentText("点击返回清单管理界面")
            .setSmallIcon(android.R.drawable.ic_menu_search)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    @SuppressLint("ClickableViewAccessibility", "InflateParams")
    private fun showFloatingWindow() {
        val inflater = LayoutInflater.from(this)
        val view = inflater.inflate(R.layout.layout_floating_bar, null)
        floatingView = view

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 24
            y = 220
        }

        // Draggable header
        val dragHandle = view.findViewById<View>(R.id.dragHandle)
        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f

        dragHandle.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initialX + (event.rawX - touchX).toInt()
                    params.y = initialY + (event.rawY - touchY).toInt()
                    try {
                        windowManager.updateViewLayout(view, params)
                    } catch (_: Exception) {
                    }
                    true
                }
                else -> false
            }
        }

        view.findViewById<TextView>(R.id.btnFloatClose).setOnClickListener {
            stopSelf()
        }

        view.findViewById<TextView>(R.id.btnFloatCopy).setOnClickListener {
            val current = items.getOrNull(currentIndex) ?: return@setOnClickListener
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("bom_item", current))
            Toast.makeText(this, "已复制：$current", Toast.LENGTH_SHORT).show()
        }

        view.findViewById<Button>(R.id.btnFloatTaobao).setOnClickListener {
            triggerPlatformSearch(ShopPlatform.TAOBAO)
        }

        view.findViewById<Button>(R.id.btnFloatPdd).setOnClickListener {
            triggerPlatformSearch(ShopPlatform.PINDUODUO)
        }

        view.findViewById<Button>(R.id.btnFloatPrev).setOnClickListener {
            if (currentIndex > 0) {
                currentIndex--
                store.updateActiveIndex(currentIndex)
                refreshFloatingUi()
            } else {
                Toast.makeText(this, "已经是第一条了", Toast.LENGTH_SHORT).show()
            }
        }

        view.findViewById<Button>(R.id.btnFloatNext).setOnClickListener {
            if (currentIndex < items.size - 1) {
                currentIndex++
                store.updateActiveIndex(currentIndex)
                refreshFloatingUi()
            } else {
                Toast.makeText(this, "已经是最后一条啦 🎉", Toast.LENGTH_SHORT).show()
            }
        }

        windowManager.addView(view, params)
        refreshFloatingUi()
    }

    private fun triggerPlatformSearch(platform: ShopPlatform) {
        val current = items.getOrNull(currentIndex) ?: return
        val service = ShopAccessibilityService.instance
        if (service == null) {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("bom_item", current))
            Toast.makeText(
                this,
                "无障碍服务未开启（已复制型号），请回到 App 开启无障碍",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        service.runSearchTask(platform, current)
    }

    private fun refreshFloatingUi() {
        val view = floatingView ?: return
        val progress = view.findViewById<TextView>(R.id.tvFloatProgress)
        val itemText = view.findViewById<TextView>(R.id.tvFloatItem)

        progress.text = "≡ $projectName  ${currentIndex + 1}/${items.size}"
        itemText.text = items.getOrNull(currentIndex) ?: ""
    }

    override fun onDestroy() {
        super.onDestroy()
        floatingView?.let {
            try {
                windowManager.removeView(it)
            } catch (_: Exception) {
            }
        }
        floatingView = null
    }
}
