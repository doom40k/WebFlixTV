# WebFlix TV — Android TV WebDAV 媒体中心

基于 **Jetpack Compose for TV** 与 **AndroidX Media3 (ExoPlayer)** 打造的 Netflix 风格 Android TV WebDAV 影音客户端。

## 核心特性

- **WebDAV 连接与认证**：支持 HTTP / HTTPS（含内网自签名证书开关）、Basic & Digest 认证、多服务器管理与连接测试。
- **Netflix 风格大屏视觉**：深炭黑 (`#141414`) + Netflix 红 (`#E50914`) 主题、顶部防抖 Hero 沉浸预览区、遥控器聚焦平滑放大与白框高亮、视频观看进度红条。
- **返回上级目录精准记忆位置**：通过 `DirectoryNavigationStack` + 目录 LRU 缓存 + 基于路径反查的 `FocusRequester` 恢复机制，返回上级目录、切换视图/排序或退出全屏看图后均可精确恢复焦点与滚动位置。
- **双视图 & 多维排序**：一键切换 **卡片网格** / **详情列表**，支持按 **文件名（自然排序）** 与 **修改日期** 升降序切换并自动持久化。
- **海量图片防 OOM 管线**：Coil 3 严格限制 18% 堆内存上限、流式 `inSampleSize` 降采样 + `RGB_565` 缩略图（内存减半）、本地 256MB LRU 紧凑 JPEG 缩略图缓存、网络并发限流（max 4/host）、快速滚动延迟加载与全屏 `HorizontalPager(beyondViewportPageCount = 1)`。
- **Media3 高性能视频播放**：硬解异步队列优化、64MB 有界防 OOM 缓冲、帧率自适应、HTTP Range 流式拖拽、防抖快进/快退 (`±10s`)、暂停/播放、倍速、画面比例、**内嵌音轨与内嵌字幕切换（含关闭字幕）**、断点续播与同目录连播。

## 构建与安装

在已联网的开发环境（JDK 17+，Android SDK 35）中使用 Android Studio 打开 `WebFlixTV` 目录，或在命令行执行：

```bash
# 运行单元测试
gradle testDebugUnitTest

# 构建 Debug APK
gradle assembleDebug

# 安装到 Android TV 设备（通过 ADB）
adb install -r app/build/outputs/apk/debug/app-debug.apk
```
