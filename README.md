# 我爱校园网

连接已适配的校园 Wi-Fi 后，使用本机保存的账号完成门户登录。支持 Android 8.0 及以上。

[下载正式版](https://github.com/chessyuan/campus-auth/releases/latest) · [下载 v1.8.7 候选测试版](https://github.com/chessyuan/campus-auth/releases/tag/v1.8.7)

安装后填写校园网账号、密码和运营商，点「保存配置并启用」。首页显示最近一次认证结果。后台调度可能受手机省电策略影响。

v1.8.7 支持后台自动连接校园 Wi-Fi。在 Android 10 或以上版本首次启用时，请在系统 WLAN 弹窗或通知中点「允许」。保持 Wi-Fi 开启，进入覆盖范围后，系统会在扫描时尝试连接。上次登录仍有效时可以直接上网。[后台连接设置与验证记录](docs/V1.8.7_BACKGROUND_WIFI.md)

凭据在应用私有空间内用 Android Keystore 加密保存。界面水印可能显示校园网账号，分享截图前请留意。[安全说明](SECURITY.md) · [Android 源码](android/) · [构建脚本](scripts/)
