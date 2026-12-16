package com.comfy.launcher

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent

/**
 * Dịch vụ Trợ năng tối thiểu: KHÔNG đọc nội dung màn hình, KHÔNG nhận sự kiện —
 * chỉ dùng lệnh hệ thống "khóa màn hình" (giống bấm nút nguồn, mở lại vẫn dùng vân tay).
 */
class LockService : AccessibilityService() {
    companion object {
        @Volatile var instance: LockService? = null
    }

    override fun onServiceConnected() { instance = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }
}
