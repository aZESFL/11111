package com.aibom.shopper

object BomParser {

    private val HEADER_HINTS = listOf(
        "序号", "编号", "名称", "物料", "零件", "元器件", "品名",
        "型号", "规格", "参数", "数量", "单价", "总价", "金额", "备注", "说明"
    )

    private val PURE_QTY_REGEX = Regex("^[x×*]\\s*\\d+.*|^\\d+\\s*(个|颗|片|根|条|套|支|卷|瓶|组|只|块|pcs|PCS)?$")
    private val PURE_PRICE_REGEX = Regex("^[¥￥\\$]\\s*[\\d.~\\-]+.*|^[\\d.~\\-]+\\s*元$")
    private val LEADING_INDEX_REGEX = Regex("^(\\d+[.、)）]|[\\-*•·①②③④⑤⑥⑦⑧⑨⑩])\\s*")
    private val MD_DECORATION_REGEX = Regex("[*`~]+")

    fun parse(rawText: String): List<String> {
        val result = mutableListOf<String>()
        val seen = HashSet<String>()

        rawText.lines().forEach { originalLine ->
            val trimmed = originalLine.trim()
            if (trimmed.isEmpty()) return@forEach

            // Skip Markdown headings or horizontal dividers
            if (trimmed.startsWith("#") || trimmed.startsWith("---")) return@forEach

            val candidate = if (trimmed.contains("|")) {
                parseMarkdownTableRow(trimmed)
            } else {
                cleanPlainLine(trimmed)
            }

            if (candidate.length >= 2 && seen.add(candidate)) {
                result.add(candidate)
            }
        }
        return result
    }

    private fun parseMarkdownTableRow(line: String): String {
        val cells = line.trim('|')
            .split("|")
            .map { MD_DECORATION_REGEX.replace(it.trim(), "") }
            .filter { it.isNotEmpty() }

        if (cells.isEmpty()) return ""

        // Skip separator row like | --- | :---: |
        if (cells.all { it.all { ch -> ch == '-' || ch == ':' || ch == ' ' } }) {
            return ""
        }

        // Skip table header row
        val headerMatches = cells.count { cell ->
            HEADER_HINTS.any { hint -> cell.contains(hint) && cell.length <= 8 }
        }
        if (headerMatches >= 2) return ""

        val usefulCells = mutableListOf<String>()
        for (cell in cells) {
            if (PURE_QTY_REGEX.matches(cell)) continue
            if (PURE_PRICE_REGEX.matches(cell)) continue
            if (cell == "-" || cell == "/" || cell == "无") continue
            usefulCells.add(cell)
            // Keep at most 2 key columns (Model + Spec) to keep search query crisp
            if (usefulCells.size >= 2) break
        }

        return usefulCells.joinToString(" ").trim()
    }

    private fun cleanPlainLine(line: String): String {
        var cleaned = MD_DECORATION_REGEX.replace(line, "").trim()
        cleaned = LEADING_INDEX_REGEX.replace(cleaned, "").trim()
        // Remove trailing price notes like "(约5元)" or "¥12"
        cleaned = cleaned.replace(Regex("[（(]\\s*(约|参考)?\\s*[¥￥]?\\d+.*?[）)]"), "").trim()
        return cleaned
    }
}
