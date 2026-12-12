package com.aibom.shopper

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class ShoppingProject(
    val id: String,
    var name: String,
    var rawText: String,
    var currentIndex: Int = 0
)

class ProjectStore(context: Context) {

    private val prefs = context.getSharedPreferences("ai_bom_shopper_prefs", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_PROJECTS = "projects_json"
        private const val KEY_ACTIVE_ID = "active_project_id"
        private const val KEY_TB_KEYWORDS = "taobao_ai_keywords"
        private const val KEY_PDD_KEYWORDS = "pdd_ai_keywords"
        private const val KEY_USE_AI_PREFIX = "use_ai_prefix"
        private const val KEY_AI_PREFIX = "ai_prefix_text"

        const val DEFAULT_TB_KEYWORDS = "淘宝问问,问问,AI万能搜,AI搜,AI助手,帮我挑"
        const val DEFAULT_PDD_KEYWORDS = "AI搜,AI助手,AI导购,问一问,帮我找"
        const val DEFAULT_AI_PREFIX = "帮我找 "

        val DEFAULT_V8_BOM = """
            ESP32-C3 SuperMini 4MB Flash 未焊排针
            0.96寸 4针 I2C OLED 显示屏 SSD1306 未焊排针
            602535 聚合物锂电池 3.7V 500mAh 带保护板 1C放电
            凯华矮轴 Kailh PG1350 Choc V1 轴体
            1027 扁平贴片震动马达 3V 直径10mm 厚度2.7mm
            9042 无源贴片蜂鸣器 3V 直径9mm 厚度4.2mm
            WS2812B 2020 裸灯珠 贴片 RGB
            迷你 TP4054 Type-C 锂电池充电板 500mA 尺寸12x17mm
            SS-12D00G3 拨动开关 3脚 3mm柄 500mA
            ME6211C33M5G SOT-23-5 3.3V LDO 稳压芯片
            SOT-23-5 转 DIP 转接板
            470uF 6.3V 矮脚电解电容 高度7mm以内
            100uF 6.3V 贴片或直插电解电容
            S8050 三极管 NPN
            1N5819 肖特基二极管
            30AWG 硅胶细导线
            M1.6x10mm 自攻螺丝
            704 中性硅橡胶 绝缘胶
        """.trimIndent()
    }

    fun loadProjects(): MutableList<ShoppingProject> {
        val jsonStr = prefs.getString(KEY_PROJECTS, null)
        if (jsonStr.isNullOrBlank()) {
            val defaultProject = ShoppingProject(
                id = "default_v8",
                name = "互动玩具 V8 终版",
                rawText = DEFAULT_V8_BOM,
                currentIndex = 0
            )
            val list = mutableListOf(defaultProject)
            saveProjects(list)
            setActiveProjectId(defaultProject.id)
            return list
        }

        val list = mutableListOf<ShoppingProject>()
        try {
            val arr = JSONArray(jsonStr)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(
                    ShoppingProject(
                        id = obj.optString("id", "proj_$i"),
                        name = obj.optString("name", "未命名项目"),
                        rawText = obj.optString("rawText", ""),
                        currentIndex = obj.optInt("currentIndex", 0)
                    )
                )
            }
        } catch (_: Exception) {
            // Fallback if corrupted
        }

        if (list.isEmpty()) {
            val fallback = ShoppingProject("default_v8", "互动玩具 V8 终版", DEFAULT_V8_BOM, 0)
            list.add(fallback)
            saveProjects(list)
        }
        return list
    }

    fun saveProjects(projects: List<ShoppingProject>) {
        val arr = JSONArray()
        projects.forEach { p ->
            val obj = JSONObject()
            obj.put("id", p.id)
            obj.put("name", p.name)
            obj.put("rawText", p.rawText)
            obj.put("currentIndex", p.currentIndex)
            arr.put(obj)
        }
        prefs.edit().putString(KEY_PROJECTS, arr.toString()).apply()
    }

    fun getActiveProject(): ShoppingProject {
        val projects = loadProjects()
        val activeId = prefs.getString(KEY_ACTIVE_ID, null)
        return projects.firstOrNull { it.id == activeId } ?: projects.first()
    }

    fun setActiveProjectId(id: String) {
        prefs.edit().putString(KEY_ACTIVE_ID, id).apply()
    }

    fun updateActiveProject(rawText: String, currentIndex: Int? = null) {
        val projects = loadProjects()
        val activeId = prefs.getString(KEY_ACTIVE_ID, projects.first().id)
        val target = projects.firstOrNull { it.id == activeId } ?: projects.first()
        target.rawText = rawText
        if (currentIndex != null) {
            target.currentIndex = currentIndex
        }
        saveProjects(projects)
    }

    fun updateActiveIndex(newIndex: Int) {
        val projects = loadProjects()
        val activeId = prefs.getString(KEY_ACTIVE_ID, projects.first().id)
        val target = projects.firstOrNull { it.id == activeId } ?: projects.first()
        target.currentIndex = newIndex
        saveProjects(projects)
    }

    fun getTaobaoKeywords(): List<String> {
        val raw = prefs.getString(KEY_TB_KEYWORDS, DEFAULT_TB_KEYWORDS) ?: DEFAULT_TB_KEYWORDS
        return raw.split(",", "，").map { it.trim() }.filter { it.isNotEmpty() }
    }

    fun getPddKeywords(): List<String> {
        val raw = prefs.getString(KEY_PDD_KEYWORDS, DEFAULT_PDD_KEYWORDS) ?: DEFAULT_PDD_KEYWORDS
        return raw.split(",", "，").map { it.trim() }.filter { it.isNotEmpty() }
    }

    fun getTaobaoKeywordsRaw(): String =
        prefs.getString(KEY_TB_KEYWORDS, DEFAULT_TB_KEYWORDS) ?: DEFAULT_TB_KEYWORDS

    fun getPddKeywordsRaw(): String =
        prefs.getString(KEY_PDD_KEYWORDS, DEFAULT_PDD_KEYWORDS) ?: DEFAULT_PDD_KEYWORDS

    fun isUseAiPrefix(): Boolean = prefs.getBoolean(KEY_USE_AI_PREFIX, false)

    fun getAiPrefix(): String = prefs.getString(KEY_AI_PREFIX, DEFAULT_AI_PREFIX) ?: DEFAULT_AI_PREFIX

    fun saveSettings(tbKeywords: String, pddKeywords: String, usePrefix: Boolean, prefixText: String) {
        prefs.edit()
            .putString(KEY_TB_KEYWORDS, tbKeywords.ifBlank { DEFAULT_TB_KEYWORDS })
            .putString(KEY_PDD_KEYWORDS, pddKeywords.ifBlank { DEFAULT_PDD_KEYWORDS })
            .putBoolean(KEY_USE_AI_PREFIX, usePrefix)
            .putString(KEY_AI_PREFIX, prefixText.ifBlank { DEFAULT_AI_PREFIX })
            .apply()
    }
}
