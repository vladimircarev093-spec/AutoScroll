package com.example.autoscroll

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class AutoService : AccessibilityService() {

    companion object {
        @Volatile var instance: AutoService? = null
        @Volatile var status: String = "Не запущено"

        // Приложения, в которых работаем (в остальных ничего не нажимаем)
        val APPS = setOf(
            "com.zhiliaoapp.musically", "com.ss.android.ugc.trill",
            "com.instagram.android", "com.google.android.youtube"
        )
        val LIVE_LABELS = setOf(
            "live", "в эфире", "прямой эфир", "в прямом эфире", "эфир", "трансляция"
        )
        val SHARE_LABELS = listOf("share", "поделиться", "send", "отправить")
        val COPY_LABELS = listOf("copy link", "скопировать ссылку", "копировать ссылку")
    }

    var running = false
        private set

    private val handler = Handler(Looper.getMainLooper())

    private val cycle = object : Runnable {
        override fun run() {
            if (!running) return
            val p = getSharedPreferences("cfg", MODE_PRIVATE)
            val w = resources.displayMetrics.widthPixels
            val h = resources.displayMetrics.heightPixels
            val intervalMs = p.getInt("interval", 5).coerceAtLeast(4) * 1000L
            val ignoreTop = p.getInt("ignoreTop", 8)
            val fbX = p.getInt("shareX", 0)
            val fbY = p.getInt("shareY", 0)
            handler.postDelayed(this, intervalMs)

            val root = rootInActiveWindow
            val pkg = root?.packageName?.toString()
            if (root == null || pkg !in APPS) {
                status = "Открой TikTok / Instagram / YouTube (сейчас: $pkg)"
                return
            }

            // 1) Эфир — только листаем
            if (isLive(root, w, h, ignoreTop)) {
                status = "Эфир — просто листаю"
                swipeUp(w, h)
                return
            }

            // 2) Ищем кнопку «Поделиться» сами
            val share = findShare(root, w, h)
            if (share != null) {
                clickNode(share)
            } else if (fbX > 0 && fbY > 0) {
                tap(w * fbX / 100f, h * fbY / 100f)
            } else {
                status = "Кнопка «Поделиться» не найдена — листаю"
                swipeUp(w, h)
                return
            }

            // 3) Через 1,2 сек ищем «Скопировать ссылку»
            handler.postDelayed({ afterShare(w, h) }, 1200)
        }
    }

    private fun afterShare(w: Int, h: Int) {
        if (!running) return
        val root = rootInActiveWindow
        val copied = root != null && clickCopy(root)
        if (copied) {
            status = "Ссылка скопирована, листаю"
        } else {
            status = "«Скопировать ссылку» не найдено — закрываю окно, листаю"
            performGlobalAction(GLOBAL_ACTION_BACK)
        }
        handler.postDelayed({ if (running) swipeUp(w, h) }, 1000)
    }

    fun start() {
        if (running) return
        running = true
        status = "Запущено"
        handler.post(cycle)
    }

    fun stop() {
        running = false
        handler.removeCallbacksAndMessages(null)
        status = "Остановлено"
    }

    // ---------- поиск элементов на экране ----------

    private fun walk(node: AccessibilityNodeInfo?, depth: Int, visit: (AccessibilityNodeInfo) -> Boolean): Boolean {
        if (node == null || depth > 40) return false
        if (visit(node)) return true
        for (i in 0 until node.childCount) {
            if (walk(node.getChild(i), depth + 1, visit)) return true
        }
        return false
    }

    private fun labels(n: AccessibilityNodeInfo): List<String> =
        listOf(n.text, n.contentDescription)
            .mapNotNull { it?.toString()?.trim()?.lowercase() }
            .filter { it.isNotEmpty() }

    private fun isLive(root: AccessibilityNodeInfo, w: Int, h: Int, ignoreTopPercent: Int): Boolean {
        val minTop = h * ignoreTopPercent / 100
        return walk(root, 0) { n ->
            if (!n.isVisibleToUser) {
                false
            } else {
                val r = Rect()
                n.getBoundsInScreen(r)
                r.top >= minTop && labels(n).any { it in LIVE_LABELS || it.startsWith("live ") }
            }
        }
    }

    private fun findShare(root: AccessibilityNodeInfo, w: Int, h: Int): AccessibilityNodeInfo? {
        var found: AccessibilityNodeInfo? = null
        walk(root, 0) { n ->
            val r = Rect()
            n.getBoundsInScreen(r)
            val inColumn = r.centerX() > w * 0.75 && r.centerY() > h * 0.30 && r.centerY() < h * 0.92
            if (inColumn && n.isVisibleToUser &&
                labels(n).any { l -> SHARE_LABELS.any { l == it || l.startsWith("$it ") } }
            ) {
                found = n
                true
            } else {
                false
            }
        }
        return found
    }

    private fun clickCopy(root: AccessibilityNodeInfo): Boolean {
        var found: AccessibilityNodeInfo? = null
        walk(root, 0) { n ->
            if (n.isVisibleToUser && labels(n).any { l -> COPY_LABELS.any { l.contains(it) } }) {
                found = n
                true
            } else {
                false
            }
        }
        val n = found ?: return false
        return clickNode(n)
    }

    private fun clickNode(n: AccessibilityNodeInfo): Boolean {
        var cur: AccessibilityNodeInfo? = n
        while (cur != null && !cur.isClickable) cur = cur.parent
        if (cur != null && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
        val r = Rect()
        n.getBoundsInScreen(r)
        tap(r.exactCenterX(), r.exactCenterY())
        return true
    }

    // ---------- жесты ----------

    private fun tap(x: Float, y: Float) {
        val path = Path().apply { moveTo(x, y) }
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 60))
            .build()
        dispatchGesture(g, null, null)
    }

    private fun swipeUp(w: Int, h: Int) {
        val path = Path().apply {
            moveTo(w * 0.5f, h * 0.78f)
            lineTo(w * 0.5f, h * 0.25f)
        }
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 250))
            .build()
        dispatchGesture(g, null, null)
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        stop()
        instance = null
        return super.onUnbind(intent)
    }
}
