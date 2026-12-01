# 本仓库相对上游的修改说明

本仓库基于 [bjzhou/PhotonCamera](https://github.com/bjzhou/PhotonCamera) 修改，
上游以 **Apache License 2.0** 发布（见 `LICENSE`）。

依据 Apache License 2.0 第 4(b) 条「修改过的文件须带有显著声明」，本文件集中记录
所有改动。上游版本基线：`38fb1bff7`（v1.29.2.1+）。

## 新增功能

### 1. 小米妙享背屏取景（Xiaomi 17 Pro / Pro Max）

- 背屏作为独立 `displayId=1` 的 presentation display 使用，通过
  `ActivityOptions.setLaunchDisplayId()` 在主屏之外并行运行一个取景 Activity。
- 背屏预览取相机**第二路 Surface 输出**（标准 `Camera2` 多输出），
  与主屏共用同一条拍照/录像管线。
- 支持：实时取景、背屏快门拍照/录像、留黑等比显示、避开左侧摄像头模组。

新增文件：

```
app/src/main/java/com/hinnka/mycamera/reardisplay/RearDisplayProbe.kt
app/src/main/java/com/hinnka/mycamera/reardisplay/RearDisplayHostActivity.kt
app/src/main/java/com/hinnka/mycamera/reardisplay/RearDisplayBridge.kt
app/src/main/java/com/hinnka/mycamera/reardisplay/RearCameraPresentation.kt
```

### 2. 杜比视界直录（实验性）

- 主摄 4K30 HDR 直录，不做 LUT/配方处理。

新增文件：

```
app/src/main/java/com/hinnka/mycamera/video/DolbyVisionActivity.java
app/src/main/java/com/hinnka/mycamera/video/DolbyVisionRecorder.kt
```

## 修改的上游文件

| 文件 | 改动内容 |
|---|---|
| `camera/Camera2Controller.kt` | 增加第二路背屏 Surface 输出（`setRearPreviewSurface`、`addPreviewTargets`、会话 OutputConfiguration）；杜比视界会话与首帧回调 |
| `viewmodel/CameraViewModel.kt` | 背屏取景状态与 Surface 桥接；杜比视界状态 |
| `ui/camera/CameraScreen.kt` | 背屏取景开关入口；`ON_PAUSE` 时为背屏保活相机 |
| `ui/camera/CameraTopSheet.kt` | 设置面板「背屏取景」开关；杜比视界设置项；补回 `VideoOptionChip` / `SectionLabel` |
| `MainActivity.kt` | 背屏 Activity 启动与生命周期；仅 debug 启用的调试广播 |
| `video/VideoCapabilitiesResolver.kt` | 杜比视界能力解析 |
| `res/values/strings.xml`、`res/values-zh-rCN/strings.xml` | 新增文案 |
| `AndroidManifest.xml` | 注册背屏 Activity 与杜比视界 Activity |

## 已知限制

- 背屏取景目前仅适配小米 17 Pro / Pro Max（依赖其 `displayId=1` 的背部屏幕）。
- **录像过程中背屏不刷新**：本机 HAL 在「主预览 + 录像 + 背屏」三路输出下，
  停止录像会出现 `waitUntilDrainedLocked` 超时（`CAMERA_ERROR 3`）。
  因此背屏输出仅在照片模式挂载，视频模式保留最后一帧。
- 调试广播（`com.hinnka.mycamera.debug.*`）仅在 debug 构建注册，
  release 构建不可用，避免外部应用触发拍照。

## 第三方组件

以下组件遵循其各自的许可，本项目**不对其重新授权**，详见仓库内对应许可文件：

- `app/src/main/assets/u2netp/` — 抠图模型
- `app/src/main/assets/spektrafilm/`、`app/src/main/assets/fotufilm/` — 胶片模拟与色彩科学资产
- `app/src/main/cpp/LibRaw/` — LGPL / CDDL
- `app/src/main/cpp/libjpeg-turbo/`、`app/src/main/cpp/libultrahdr/` — 各自许可见文件头

## 上游版权

```
Copyright 2025-2026 Hinnka and Photon Camera contributors
Licensed under the Apache License, Version 2.0
```

本仓库的修改部分同样以 Apache License 2.0 发布。
