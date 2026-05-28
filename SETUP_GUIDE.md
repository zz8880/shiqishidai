# 石器时代助手 Android 版 - 搭建指南

## 一、安装 Android Studio

1. 下载 Android Studio: https://developer.android.com/studio
2. 安装时选择默认设置，确保安装 Android SDK
3. 安装完成后，打开 Android Studio

## 二、导入项目

1. 打开 Android Studio → File → Open
2. 选择 `G:\coding\ShiqiAssistant` 目录
3. 等待 Gradle 同步完成（首次可能需要下载依赖，耗时较长）

## 三、配置 OpenCV

由于 OpenCV Android SDK 不在 Maven 仓库中，需要手动导入：

1. 下载 OpenCV Android SDK: https://opencv.org/releases/
   - 选择 4.x 版本，下载 `opencv-4.x.0-android-sdk.zip`
2. 解压后，将 `sdk/java` 目录复制到项目根目录，重命名为 `opencv`
3. 在 `opencv/` 目录下创建 `build.gradle.kts`:
```kotlin
plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "org.opencv"
    compileSdk = 34
    defaultConfig { minSdk = 24 }
}
```
4. 在 `settings.gradle.kts` 中添加 `include(":opencv")`
5. 在 `app/build.gradle.kts` 中取消注释 `implementation(project(":opencv"))`
6. 点击 Sync Now

## 四、连接 MuMu 模拟器

MuMu 模拟器默认 ADB 端口为 7555:

```bash
# 在 Android Studio 的 Terminal 中执行
adb connect 127.0.0.1:7555
```

如果默认端口不行，试试:
```bash
adb connect 127.0.0.1:16384
adb connect 127.0.0.1:62001
```

在 Android Studio 中应该能看到 MuMu 设备出现在设备列表中。

## 五、运行项目

1. 确保模拟器已连接（设备列表中可见）
2. 点击 Android Studio 的 Run 按钮（绿色三角）
3. 等待编译安装完成

## 六、使用前配置

安装后首次运行需要开启3个权限：

1. **悬浮窗权限**: 设置 → 应用 → 特殊权限 → 显示在其他应用上层 → 允许
2. **无障碍服务**: 设置 → 无障碍 → 石器助手 → 开启
3. **截屏权限**: 启动时系统弹窗询问，点击"立即开始"

## 七、常见问题

### Gradle 同步失败
- 检查网络连接（可能需要配置代理）
- 确保安装了 Android SDK 34

### 找不到 MuMu 设备
- 确保模拟器已启动
- 尝试不同的 ADB 端口
- 在 MuMu 设置中开启"开发者选项"和"USB调试"

### 无障碍服务无法开启
- 部分模拟器需要在"开发者选项"中额外授权
- 重启模拟器后重试
