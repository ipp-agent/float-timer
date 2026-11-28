# FloatTimer · Android 悬浮计时器

一个可以悬浮在任意 App 之上的 Android 计时工具。无需切换应用，拖到顺手的位置，随时瞄一眼；时间到了会响铃、振动并推送通知。

![FloatTimer](docs/app-preview.png)

## 功能

- **扁平悬浮条**：悬浮窗采用扁平化时间条，不再使用大圆环，体积更小；可自由拖动并自动吸附到屏幕边缘，位置自动保存；轻触展开完整控制面板
- **三种模式**：倒计时、秒表（计次/圈速）、番茄钟（专注 / 短休息 / 长休息自动循环）
- **快捷时长**：1 / 5 / 10 / 15 / 25 / 30 / 60 分钟一键切换，支持 ±1 分钟微调
- **循环倒计时**：单次、3 次、5 次或无限循环，可配合「自动开始下一轮」连续计时
- **圆环进度**：环形显示剩余时间或当前秒数，结束时变红
- **浮窗透明度**：0~100% 滑块无级调节，拖动实时生效，减少遮挡
- **结束提醒**：合成提示音 + 振动 + 高优先级桌面通知，可分别开关；通知文案按倒计时 / 秒表 / 番茄钟区分
- **秒表计次**：记录最近计次与最快单圈，主界面直接查看
- **通知栏控制**：常驻通知显示进度与时间，可直接开始/暂停、重置或 +1 分钟
- **时间准确**：基于绝对时间戳计算，切到后台或锁屏后依然准确
- **持久化**：模式、时长、循环、开关、浮窗位置与透明度全部保存在本地
- **设置项**：倒计时自定义时长、番茄钟三阶段时长、自动开始下一阶段、深浅主题（浮窗同步换色）
- **模式化界面**：切换秒表/番茄钟时自动隐藏不相关的快捷时长与重复设置，避免误触跳转
- **稳定布局**：圆盘与主控制区位置固定，切换三种模式时不再上下跳动
- **沉浸式适配**：正确处理状态栏、导航栏与输入法 insets，界面不再被状态栏遮挡

## GitHub Actions 自动编译

仓库内置 `.github/workflows/build.yml`。每次 `push` 到 `main` / `master`、PR 或手动触发时都会自动构建：

1. 检出代码 → 安装 JDK 17 → 配置 Gradle
2. 执行 `./gradlew testDebugUnitTest` 运行单元测试
3. 执行 `./gradlew assembleRelease` 产出可安装的 `FloatTimer-v<版本号>.apk`（R8 压缩），上传为 Artifact（保留 90 天）

### 下载 APK

- 进入仓库 **Actions** 标签 → 选择最新一次成功的构建 → 在页面底部下载 **FloatTimer-APK**
- 或者在仓库 **Releases** 下载（推送 `v*` 标签时会自动创建 Release 并附带 APK）

### 本地编译

```bash
git clone https://github.com/ipp-agent/float-timer.git
cd float-timer
./gradlew testDebugUnitTest
./gradlew assembleRelease
```

APK 位于 `app/build/outputs/apk/release/FloatTimer-v<版本号>.apk`。

### APK 体积

Release 构建开启 R8 代码压缩与资源裁剪：

- Debug APK：约 950 KB
- Release APK：约 130 KB

Release APK 使用组织签名密钥签名：CI 从 organization secrets 读取 `SHARED_KEYSTORE_BASE64` / `SHARED_KEYSTORE_PASSWORD` / `SHARED_KEY_ALIAS` / `SHARED_KEY_PASSWORD`，解码 keystore 后注入环境变量，由 `app/build.gradle.kts` 生成 release 签名配置。同一把密钥可保证各版本签名一致，直接覆盖安装升级，无需卸载。

本地未配置上述环境变量时自动回退 debug 签名（仅供本地调试）。首次从旧的 debug 签名版本迁移到组织签名版本，仍需卸载一次，之后即可直接覆盖升级。

## 安装与使用

1. 安装 APK 后打开应用
2. 点击「授予悬浮窗权限」，在系统设置中允许本应用的「显示在其他应用上层」权限
3. Android 13+ 请允许通知权限
4. 点击「启动悬浮窗」，屏幕上出现圆形浮窗
5. 拖动浮窗移动位置，**轻触浮窗**展开面板，可切换模式、开始/暂停、重置、计次、最小化或关闭

> 仍需帮助？在浮窗展开面板中点「关闭浮窗」即可停止前台服务。

## 技术栈

- Kotlin + Android SDK（无 AndroidX / 第三方 UI 依赖）
- `Service` 前台服务 + `WindowManager.TYPE_APPLICATION_OVERLAY` 悬浮窗
- `SharedPreferences` 状态持久化，`Handler` 驱动 250ms 刷新
- Gradle 8.9 + Android Gradle Plugin 8.6.1，JDK 17
- JUnit 4 单元测试，计时状态机通过可注入时钟实现纯 JVM 测试

## 单元测试

`TimerStore` 的所有计时逻辑都通过 `nowProvider` 获取当前时间，因此无需 Android 环境即可测试：

```bash
./gradlew testDebugUnitTest
```

测试覆盖倒计时、暂停/恢复、循环轮次、番茄钟阶段流转、秒表计次、模式切换、重置、时长微调、快捷预设与浮窗透明度等逻辑，位于 `app/src/test/java/com/ippceo/floattimer/TimerStoreTest.kt`。

## 项目结构

```
.
├── .github/workflows/build.yml   # 运行测试、编译并发布 APK
├── app/
│   ├── build.gradle.kts
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml
│       │   ├── java/com/ippceo/floattimer/
│       │   │   ├── MainActivity.kt          # 主界面与设置
│       │   │   ├── FloatingTimerService.kt  # 前台服务、悬浮窗、提醒
│       │   │   ├── TimerStore.kt            # 计时状态机与持久化
│       │   │   └── TimerDialView.kt         # 自绘圆环进度
│       │   └── res/                         # 布局、主题、图标
│       └── test/java/com/ippceo/floattimer/
│           └── TimerStoreTest.kt            # 计时逻辑单元测试
├── gradle/wrapper/                      # 保证 CI 与本地版本一致
└── gradlew
```

## License

MIT © FloatTimer Contributors
