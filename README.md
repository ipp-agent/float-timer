# FloatTimer · Android 悬浮计时器

一个可以悬浮在任意应用之上的 Android 倒计时工具。无需切换应用，拖到顺手的位置，随时查看剩余时间；时间到了会响铃、振动并推送通知。

![FloatTimer](docs/app-preview.png)

## 功能

- **扁平悬浮条**：悬浮窗采用扁平化时间条，体积更小；可自由拖动并自动吸附到屏幕边缘，位置自动保存；轻触展开完整控制面板
- **倒计时**：支持 1–180 分钟自定义时长，提供常用快捷时长与 ±1 分钟微调
- **循环倒计时**：单次、多次或无限循环；循环轮次与进度会持久化
- **圆环进度**：环形显示剩余时间，结束时变红
- **浮窗透明度**：0–100% 滑块无级调节，拖动实时生效，减少遮挡
- **浮窗外观**：可选背景色与边框跑马灯颜色，跑马灯按当前分钟进度移动
- **结束提醒**：合成提示音 + 振动 + 高优先级桌面通知，提示音、振动和通知可分别开关
- **通知栏控制**：常驻通知显示进度与时间，可直接开始/暂停、重置或 +1 分钟
- **时间准确**：基于绝对时间戳计算，切到后台或锁屏后依然准确
- **持久化**：时长、循环、开关、浮窗位置、透明度与外观设置全部保存在本地
- **沉浸式适配**：正确处理状态栏、导航栏与输入法 insets，界面不会被系统栏遮挡

## 安装与使用

1. 从 [Releases](https://github.com/ipp-agent/float-timer/releases) 下载 APK 并安装。
2. 打开应用，授予「显示在其他应用上层」权限。
3. Android 13 及以上请允许通知权限。
4. 点击「启动悬浮窗」，屏幕上出现悬浮条。
5. 拖动悬浮条移动位置；轻触悬浮条可展开控制面板，停止服务或调整设置。

## 下载与构建

推送 `v*` 标签时，GitHub Actions 会运行单元测试、构建签名 APK 并发布 GitHub Release；日常提交也会构建 debug APK 供调试。本地构建需要 JDK 17 和 Android SDK：

```bash
./gradlew testDebugUnitTest
./gradlew assembleRelease
```

Release APK 使用组织签名密钥签名，可直接覆盖升级。产物位于 `app/build/outputs/apk/release/`。

## 隐私与权限

- **悬浮窗权限**：仅用于在当前应用中显示计时浮窗。
- **通知权限**：用于常驻状态通知和倒计时结束提醒。
- **振动与音频**：仅在用户开启对应开关且倒计时结束时触发。
- 所有计时和外观设置仅保存在应用私有 `SharedPreferences`，不上传、不接入统计或广告组件。

## 技术栈

- Kotlin + Android SDK（无 AndroidX / 第三方 UI 依赖）
- 前台 `Service` + `WindowManager.TYPE_APPLICATION_OVERLAY`
- `SharedPreferences` 状态持久化，`Handler` 驱动 250ms 刷新
- JUnit 4；计时状态机通过可注入时钟实现纯 JVM 测试

## License

MIT © FloatTimer Contributors
