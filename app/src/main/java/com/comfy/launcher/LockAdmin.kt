package com.comfy.launcher

import android.app.admin.DeviceAdminReceiver

/** Quyền "Quản trị thiết bị" chỉ dùng để tắt (khóa) màn hình khi chạm 2 lần. */
class LockAdmin : DeviceAdminReceiver()
