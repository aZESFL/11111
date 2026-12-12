package com.aibom.shopper

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import kotlin.random.Random

enum class ShopPlatform(val displayName: String, val packageName: String) {
    TAOBAO("淘宝", "com.taobao.taobao"),
    PINDUODUO("拼多多", "com.xunmeng.pinduoduo")
}

class ShopAccessibilityService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private var currentTaskToken = 0

    companion object {
        @Volatile
        var instance: ShopAccessibilityService? = null
            private set

        fun isServiceRunning(): Boolean = instance != null
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Driven actively by user taps on the floating bar
    }

    override fun onInterrupt() {
        // No-op
    }

    override fun onDestroy() {
        super.onDestroy()
        if (instance === this) {
            instance = null
        }
        handler.removeCallbacksAndMessages(null)
    }

    fun runSearchTask(platform: ShopPlatform, rawItem: String) {
        val store = ProjectStore(this)
        val aiKeywords = when (platform) {
            ShopPlatform.TAOBAO -> store.getTaobaoKeywords()
            ShopPlatform.PINDUODUO -> store.getPddKeywords()
        }
        val queryForAi = if (store.isUseAiPrefix()) {
            "${store.getAiPrefix()}$rawItem"
        } else {
            rawItem
        }

        // Always copy to clipboard first as safety net
        copyToClipboard(rawItem)

        val launchIntent = packageManager.getLaunchIntentForPackage(platform.packageName)
        if (launchIntent == null) {
            showToast("手机上未检测到 ${platform.displayName}，已复制型号到剪贴板")
            return
        }

        currentTaskToken++
        val token = currentTaskToken
        handler.removeCallbacksAndMessages(null)

        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        try {
            startActivity(launchIntent)
        } catch (_: Exception) {
            showToast("拉起 ${platform.displayName} 失败，请检查小米「后台弹出界面」权限")
            return
        }

        showToast("正在打开 ${platform.displayName} 并填入型号…")
        waitForAppAndExecute(token, platform, aiKeywords, queryForAi, rawItem, attempt = 0)
    }

    private fun waitForAppAndExecute(
        token: Int,
        platform: ShopPlatform,
        aiKeywords: List<String>,
        queryForAi: String,
        rawItem: String,
        attempt: Int
    ) {
        if (token != currentTaskToken) return

        val root = rootInActiveWindow
        val pkg = root?.packageName?.toString()

        if (pkg != platform.packageName) {
            if (attempt < 14) {
                handler.postDelayed(
                    { waitForAppAndExecute(token, platform, aiKeywords, queryForAi, rawItem, attempt + 1) },
                    450L
                )
            } else {
                showToast("等待 ${platform.displayName} 超时，已复制到剪贴板可直接粘贴")
            }
            return
        }

        // Human-like pause before interacting
        val pauseMs = Random.nextLong(650L, 1150L)
        handler.postDelayed({
            if (token != currentTaskToken) return@postDelayed
            val activeRoot = rootInActiveWindow ?: return@postDelayed

            // Step 1: Try AI entry button first
            val aiNode = findNodeByKeywords(activeRoot, aiKeywords)
            if (aiNode != null && clickSelfOrParent(aiNode)) {
                handler.postDelayed({
                    if (token != currentTaskToken) return@postDelayed
                    fillAndSubmit(queryForAi, isAiMode = true)
                }, Random.nextLong(1100L, 1600L))
                return@postDelayed
            }

            // Step 2: Check if an EditText is already on screen (user already inside AI or search page)
            val existingEdit = findEditableNode(activeRoot)
            if (existingEdit != null) {
                fillAndSubmit(queryForAi, isAiMode = false)
                return@postDelayed
            }

            // Step 3: Fallback to normal search bar
            val searchEntryHints = listOf("搜索", "搜一搜", "搜商品", "找宝贝", "搜索商品")
            val searchBar = findNodeByKeywords(activeRoot, searchEntryHints)
            if (searchBar != null && clickSelfOrParent(searchBar)) {
                handler.postDelayed({
                    if (token != currentTaskToken) return@postDelayed
                    fillAndSubmit(rawItem, isAiMode = false)
                }, Random.nextLong(850L, 1300L))
            } else {
                showToast("未找到搜索入口，已复制型号到剪贴板，请直接粘贴")
            }
        }, pauseMs)
    }

    private fun fillAndSubmit(textToFill: String, isAiMode: Boolean) {
        val root = rootInActiveWindow ?: run {
            showToast("页面未就绪，已复制到剪贴板")
            return
        }
        val editNode = findEditableNode(root)
        if (editNode == null) {
            showToast("未找到输入框，已复制到剪贴板，请点一下输入框粘贴")
            return
        }

        editNode.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        editNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)

        val args = Bundle().apply {
            putCharSequence(
                AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                textToFill
            )
        }
        val setOk = editNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        if (!setOk) {
            copyToClipboard(textToFill)
            editNode.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        }

        handler.postDelayed({
            val submitRoot = rootInActiveWindow ?: return@postDelayed
            val submitKeywords = if (isAiMode) {
                listOf("发送", "提问", "搜索", "问一下", "提交")
            } else {
                listOf("搜索", "发送", "找同款")
            }

            val submitBtn = findSubmitButton(submitRoot, submitKeywords)
            if (submitBtn != null && clickSelfOrParent(submitBtn)) {
                return@postDelayed
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val latestEdit = findEditableNode(submitRoot)
                latestEdit?.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
            }
        }, Random.nextLong(450L, 850L))
    }

    private fun findNodeByKeywords(
        node: AccessibilityNodeInfo?,
        keywords: List<String>
    ): AccessibilityNodeInfo? {
        if (node == null) return null
        val text = node.text?.toString()?.trim().orEmpty()
        val desc = node.contentDescription?.toString()?.trim().orEmpty()

        for (kw in keywords) {
            if (kw.isNotEmpty() && (text.contains(kw, ignoreCase = true) || desc.contains(kw, ignoreCase = true))) {
                // Avoid matching huge unrelated paragraphs
                if (text.length <= 24 && desc.length <= 24) {
                    return node
                }
            }
        }

        for (i in 0 until node.childCount) {
            val found = findNodeByKeywords(node.getChild(i), keywords)
            if (found != null) return found
        }
        return null
    }

    private fun findSubmitButton(
        node: AccessibilityNodeInfo?,
        keywords: List<String>
    ): AccessibilityNodeInfo? {
        if (node == null) return null
        val className = node.className?.toString().orEmpty()
        if (!className.contains("EditText", ignoreCase = true)) {
            val text = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            for (kw in keywords) {
                if (text.equals(kw, ignoreCase = true) || desc.equals(kw, ignoreCase = true)) {
                    return node
                }
            }
        }
        for (i in 0 until node.childCount) {
            val found = findSubmitButton(node.getChild(i), keywords)
            if (found != null) return found
        }
        return null
    }

    private fun findEditableNode(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        val cls = node.className?.toString().orEmpty()
        if (node.isEditable || cls.contains("EditText", ignoreCase = true)) {
            if (node.isVisibleToUser) return node
        }
        for (i in 0 until node.childCount) {
            val found = findEditableNode(node.getChild(i))
            if (found != null) return found
        }
        return null
    }

    private fun clickSelfOrParent(node: AccessibilityNodeInfo): Boolean {
        var curr: AccessibilityNodeInfo? = node
        var depth = 0
        while (curr != null && depth < 5) {
            if (curr.isClickable) {
                return curr.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            curr = curr.parent
            depth++
        }
        return false
    }

    private fun copyToClipboard(text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("bom_item", text))
    }

    private fun showToast(msg: String) {
        handler.post {
            Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show()
        }
    }
}
