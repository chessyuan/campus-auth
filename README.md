# 我爱校园网

连接已适配的校园 Wi-Fi 后，使用本机保存的账号完成门户登录。支持 Android 8.0 及以上。

[下载 v1.8.8 正式版 APK](https://github.com/chessyuan/campus-auth/releases/download/v1.8.8/WoAiCampus-v1.8.8-OneUI.apk) · [正式版说明与 SHA-256 校验文件](https://github.com/chessyuan/campus-auth/releases/latest)

安装后填写校园网账号、密码和运营商，点「保存配置并启用」。首页显示最近一次认证结果。后台调度可能受手机省电策略影响。

v1.8.8 修复了部分手机在弱信号断线后，回到覆盖区仍需手动点选校园网的问题。保持 Wi-Fi 开启，Android 10 及以上首次启用时，在系统 WLAN 弹窗或通知中点「允许」。持续断网时，应用会重新登记自己的校园网连接建议。上次登录仍有效时，连回后可直接上网。

要在熄屏时主动扫描，可在「运行设置 → 校园网自动连接 → 断网扫描权限」中开启。Android 要求此操作具有精确及后台位置权限。应用只向系统请求扫描，不读取定位坐标或附近网络列表。实际恢复时间取决于设备调度。[设置与真机验证记录](docs/V1.8.8_WIFI_RECOVERY.md)

凭据在应用私有空间内用 Android Keystore 加密保存。界面水印可能显示校园网账号，分享截图前请留意。[安全说明](SECURITY.md) · [Android 源码](android/) · [构建脚本](scripts/)
