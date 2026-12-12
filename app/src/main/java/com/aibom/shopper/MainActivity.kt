package com.aibom.shopper

import android.app.AlertDialog
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var store: ProjectStore
    private lateinit var tvPermAccessibility: TextView
    private lateinit var tvPermOverlay: TextView
    private lateinit var tvProjectName: TextView
    private lateinit var tvParsedCount: TextView
    private lateinit var etBomInput: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        store = ProjectStore(this)

        tvPermAccessibility = findViewById(R.id.tvPermAccessibility)
        tvPermOverlay = findViewById(R.id.tvPermOverlay)
        tvProjectName = findViewById(R.id.tvProjectName)
        tvParsedCount = findViewById(R.id.tvParsedCount)
        etBomInput = findViewById(R.id.etBomInput)

        setupClicks()
        loadCurrentProjectIntoUi()
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionPills()
    }

    private fun setupClicks() {
        tvPermAccessibility.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            Toast.makeText(this, "请在「已下载的应用」中开启 AI搜货助手", Toast.LENGTH_LONG).show()
        }

        tvPermOverlay.setOnClickListener {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        }

        etBomInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                updateParsedCount(s?.toString().orEmpty())
            }
        })

        findViewById<Button>(R.id.btnPaste).setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clipText = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()
            if (clipText.isNullOrBlank()) {
                Toast.makeText(this, "剪贴板里没有文字", Toast.LENGTH_SHORT).show()
            } else {
                etBomInput.setText(clipText)
                store.updateActiveProject(clipText, currentIndex = 0)
                val count = BomParser.parse(clipText).size
                Toast.makeText(this, "已粘贴并识别 $count 条零件", Toast.LENGTH_SHORT).show()
            }
        }

        findViewById<Button>(R.id.btnClear).setOnClickListener {
            etBomInput.setText("")
            store.updateActiveProject("", currentIndex = 0)
        }

        findViewById<Button>(R.id.btnSave).setOnClickListener {
            val text = etBomInput.text.toString()
            store.updateActiveProject(text)
            Toast.makeText(this, "已保存当前项目清单", Toast.LENGTH_SHORT).show()
        }

        findViewById<Button>(R.id.btnPreview).setOnClickListener {
            val parsed = BomParser.parse(etBomInput.text.toString())
            if (parsed.isEmpty()) {
                Toast.makeText(this, "没有识别到有效零件条目", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val display = parsed.mapIndexed { idx, item -> "${idx + 1}. $item" }.toTypedArray()
            AlertDialog.Builder(this)
                .setTitle("已解析的搜索条目（共 ${parsed.size} 条）")
                .setItems(display, null)
                .setPositiveButton("确定", null)
                .show()
        }

        findViewById<Button>(R.id.btnSwitchProject).setOnClickListener {
            store.updateActiveProject(etBomInput.text.toString())
            showSwitchProjectDialog()
        }

        findViewById<Button>(R.id.btnNewProject).setOnClickListener {
            store.updateActiveProject(etBomInput.text.toString())
            showNewProjectDialog()
        }

        findViewById<Button>(R.id.btnDeleteProject).setOnClickListener {
            deleteActiveProject()
        }

        findViewById<Button>(R.id.btnSettings).setOnClickListener {
            showSettingsDialog()
        }

        findViewById<Button>(R.id.btnStartFloating).setOnClickListener {
            val raw = etBomInput.text.toString()
            val parsed = BomParser.parse(raw)
            if (parsed.isEmpty()) {
                Toast.makeText(this, "清单为空，请先粘贴购买清单", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            store.updateActiveProject(raw)

            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "请先开启「悬浮窗」权限", Toast.LENGTH_LONG).show()
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                )
                return@setOnClickListener
            }

            if (!ShopAccessibilityService.isServiceRunning()) {
                Toast.makeText(this, "提示：无障碍未开启，悬浮条仍可手动复制；建议开启无障碍实现自动填词", Toast.LENGTH_LONG).show()
            }

            val svcIntent = Intent(this, FloatingOverlayService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(svcIntent)
            } else {
                startService(svcIntent)
            }
            Toast.makeText(this, "悬浮搜货条已启动，按 Home 键或直接点悬浮条开始搜货", Toast.LENGTH_SHORT).show()
        }
    }

    private fun loadCurrentProjectIntoUi() {
        val proj = store.getActiveProject()
        tvProjectName.text = "项目：${proj.name}"
        etBomInput.setText(proj.rawText)
        updateParsedCount(proj.rawText)
    }

    private fun updateParsedCount(raw: String) {
        val count = BomParser.parse(raw).size
        tvParsedCount.text = "已识别 $count 条"
    }

    private fun refreshPermissionPills() {
        val accOn = ShopAccessibilityService.isServiceRunning()
        val overlayOn = Settings.canDrawOverlays(this)

        if (accOn) {
            tvPermAccessibility.text = "无障碍：已开启 ✓"
            tvPermAccessibility.setBackgroundResource(R.drawable.bg_pill_ok)
            tvPermAccessibility.setTextColor(ContextCompat.getColor(this, R.color.status_ok))
        } else {
            tvPermAccessibility.text = "无障碍：未开启（点此去开）"
            tvPermAccessibility.setBackgroundResource(R.drawable.bg_pill_warn)
            tvPermAccessibility.setTextColor(ContextCompat.getColor(this, R.color.status_warn))
        }

        if (overlayOn) {
            tvPermOverlay.text = "悬浮窗：已开启 ✓"
            tvPermOverlay.setBackgroundResource(R.drawable.bg_pill_ok)
            tvPermOverlay.setTextColor(ContextCompat.getColor(this, R.color.status_ok))
        } else {
            tvPermOverlay.text = "悬浮窗：未开启（点此去开）"
            tvPermOverlay.setBackgroundResource(R.drawable.bg_pill_warn)
            tvPermOverlay.setTextColor(ContextCompat.getColor(this, R.color.status_warn))
        }
    }

    private fun showSwitchProjectDialog() {
        val projects = store.loadProjects()
        val names = projects.map { "${it.name} (${BomParser.parse(it.rawText).size}条)" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("切换项目清单")
            .setItems(names) { _, which ->
                store.setActiveProjectId(projects[which].id)
                loadCurrentProjectIntoUi()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun showNewProjectDialog() {
        val input = EditText(this).apply {
            hint = "输入新项目名称，例如：机械键盘DIY"
            setPadding(40, 28, 40, 28)
        }
        AlertDialog.Builder(this)
            .setTitle("新建采购项目")
            .setView(input)
            .setPositiveButton("创建") { _, _ ->
                val name = input.text.toString().trim().ifEmpty { "新项目 ${System.currentTimeMillis() % 1000}" }
                val projects = store.loadProjects()
                val newProj = ShoppingProject(
                    id = "proj_${System.currentTimeMillis()}",
                    name = name,
                    rawText = "",
                    currentIndex = 0
                )
                projects.add(newProj)
                store.saveProjects(projects)
                store.setActiveProjectId(newProj.id)
                loadCurrentProjectIntoUi()
                Toast.makeText(this, "已创建项目「$name」，现在可以粘贴清单了", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun deleteActiveProject() {
        val projects = store.loadProjects()
        if (projects.size <= 1) {
            Toast.makeText(this, "至少保留一个项目，你可以点「清空」重写清单", Toast.LENGTH_SHORT).show()
            return
        }
        val active = store.getActiveProject()
        AlertDialog.Builder(this)
            .setTitle("删除项目「${active.name}」？")
            .setMessage("删除后该项目的清单无法恢复。")
            .setPositiveButton("删除") { _, _ ->
                projects.removeAll { it.id == active.id }
                store.saveProjects(projects)
                store.setActiveProjectId(projects.first().id)
                loadCurrentProjectIntoUi()
                Toast.makeText(this, "已删除", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun showSettingsDialog() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(44, 24, 44, 12)
        }

        val lblTb = TextView(this).apply { text = "淘宝 AI 入口按钮关键词（逗号分隔）：" }
        val etTb = EditText(this).apply { setText(store.getTaobaoKeywordsRaw()) }

        val lblPdd = TextView(this).apply {
            text = "拼多多 AI 入口按钮关键词（逗号分隔）："
            setPadding(0, 16, 0, 0)
        }
        val etPdd = EditText(this).apply { setText(store.getPddKeywordsRaw()) }

        val cbPrefix = CheckBox(this).apply {
            text = "喂给 AI 时自动加上前缀提示词"
            isChecked = store.isUseAiPrefix()
        }
        val etPrefix = EditText(this).apply {
            hint = "例如：帮我找 "
            setText(store.getAiPrefix())
        }

        container.addView(lblTb)
        container.addView(etTb)
        container.addView(lblPdd)
        container.addView(etPdd)
        container.addView(cbPrefix)
        container.addView(etPrefix)

        AlertDialog.Builder(this)
            .setTitle("自定义 AI 入口按钮词")
            .setView(container)
            .setPositiveButton("保存") { _, _ ->
                store.saveSettings(
                    tbKeywords = etTb.text.toString(),
                    pddKeywords = etPdd.text.toString(),
                    usePrefix = cbPrefix.isChecked,
                    prefixText = etPrefix.text.toString()
                )
                Toast.makeText(this, "设置已保存", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("取消", null)
            .show()
    }
}
