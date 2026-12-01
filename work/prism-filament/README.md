# 折光舱 · Filament

面向 Android 的原生全息展箱。使用 Filament 在 SurfaceView 内绘制白色箱体、VRM 和校准扫描环。前置摄像头输入由 Camera2 和 MediaPipe 在设备上处理。

## 使用

- 800×1280 设备默认全屏展示。长按场景打开暖橙环形菜单，松手后再点选。点地面光轨切正面和左右视角，环形菜单下方可以切换背面和俯视。点场景空白或关闭按钮收起，也可拖动画面。
- 内置 Raki Kazuki 和初音未来 V3。系统文件选择器还可打开带内嵌资源的 VRM。
- 默认站姿待机使用本机 AniMate 0.14.3 中 `PET_IDLE_BASE` 的七段原始 VRMA。保留动作权重，单段循环 45–90 秒后换段，交叉淡化 350 毫秒。
- 轻触头部或身体可触发 AniMate 的原始反应。角色自然待机时也会穿插短动作。滑动超过触摸阈值即可手动转动镜头。
- 可主动开启人脸跟踪并按 Android 系统提示授权。居中短暂停留后，水平可改变最多 22°，垂直最多 12°。设备有旋转传感器时也可启用姿态控制。
- 角色有自然眨眼和随观察者移动的眼神。在全屏展示下，可以点「休息」或「坐台沿」。再次点对应控件或轻触角色可让它起身。展箱安静五分钟后，角色会自动休息。
- 校准游戏依次使用正面、右侧、背面和俯视四个镜头。保持对准完成扫描。原生版的进度与已有的 WebView 版分别储存。
- 舱内菜单的「设置」中可调人脸跟踪、姿态、FXAA 和 AO，也可返回校准模式。FXAA 默认关闭，AO 默认开启。低内存设备使用烘焙墙角遮蔽及随脚骨位置和抬脚高度调整的地面接触遮蔽。其他设备配合 Filament 的半分辨率 SSAO。
- 「导入 VRMA 动作」可打开与 AniMate 工坊相同的本地 `.vrma` 文件，最高 16 MB。应用循环播放文件首段人体骨骼旋转和髋部位移。当前会话中切换内置角色可继续播放。点「停止动作」返回常规待机。
- 「工坊 → 音乐」播放本地音频时，角色按播放器的时间戳跳舞。应用用音频开头最多 38 秒估算 BPM、起拍及分段强弱，并按每 16 拍选取舞步。三段内置舞步用各自的原始节拍与变速范围匹配音乐。暂停时淡回待机，继续播放时从当前节拍接上。节拍按钮用于微调舞步。
- 工坊也提供角色和动作入口。成功打开的文件会进入收藏，收藏通过 Android 文档授权访问原文件。
- 「对话」支持输入文字和本地普通话识别，角色嘴部随朗读音量开合。「朗读来源」默认使用本地语音。选择 Edge TTS 后，应用将要朗读的回复发给微软语音服务，以「晓晓」音色合成。Edge TTS 需要联网，免 API Key。断网时直接使用本地朗读，服务失败也会回退。每次朗读重新检查当前网络。
- 取消、切换角色和退出对话会结束当前朗读并重置口型。调试日志记录实际朗读来源、回退原因和从开始请求到音轨出现语音的时间。
- 本机互动支持打招呼、坐下、休息与起身。通用 AI 对话可在「AI 服务」中配置兼容 Chat Completions 的 HTTPS 接口和模型。密钥只保留在当前会话。

## 构建

需要 JDK 17、Python 3.13 和 Android SDK 36。Filament 和 glTFIO 固定在 1.75.1。APK 面向 arm64-v8a，最低 Android 8.0，使用 GLES 3。

```powershell
.\gradlew.bat :app:assembleDebug :app:lintDebug
```

APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。首次构建需要下载 Gradle 依赖。含语音依赖和模型的源码包可直接构建。需要重新拉取原始语音资源时，运行 `python tools/stage_speech_assets.py <下载目录>`。

Edge TTS 使用 Chaquopy 封装的 [edge-tts 7.4.2](https://github.com/rany2/edge-tts/releases/tag/7.4.2)。运行时在首次使用 Edge TTS 时启动。应用用 Android MediaCodec 解码 MP3，并通过现有的 AudioTrack 和口型驱动播放。

## 渲染

- `BoothRenderer.java` 管理交换链、摄像机、白箱照明和资源生命周期。低内存设备使用全分辨率缓冲、30 FPS 目标、烘焙间接光和贴地软阴影。其他设备使用球谐间接光及实时投影。
- `FuiProjection.java` 用场景网格绘制受坐台和角色遮挡的橙色光轨与局部反光。`FuiMenu.java` 将原生文字和触控按钮对齐到渲染相机投影的位置。
- `VrmAsset.java` 解析嵌入资源的 VRM，统一 VRM 0.x 正面朝向。MToon 保留原贴图、透明度和双面设置，在低内存设备上使用轻量着色。
- `StandingIdle.java` 管理默认站姿、短待机、互动及休息姿势。各剪辑的来源、类型和字节校验值在 `app/src/main/assets/motions` 下的目录清单中。
- `AvatarMotion.java` 提供程序化待机的回退。`VrmClothData.java` 读取 VRM 的配饰骨链和碰撞体，也可识别模型里命名的头发和裙摆骨骼。
- `AvatarCloth.java` 和 `ClothDynamics.java` 在现有蒙皮骨链上以 60 Hz 施加固定点、段长、重力和惯性约束。头发与衣物使用 VRM 的球体或胶囊碰撞体，缺少配置时用躯干和腿部胶囊近似，并处理地面和台沿接触。约束设计参考 [Chiffon 实现说明](https://github.com/ruyo/Chiffon/blob/da728c59332c91111bf41b0460d2f37a4415940e/Manual/HowItWorks.en.md)。
- 缺少碰撞配置的长发会用头部、手臂、躯干、髋部和腿部胶囊检测整段骨链。初音侧躺时，求解器根据头和髋的位置将双马尾引向身体两侧，并保留原来的段长及地面接触。
- `VrmaMotion.java` 将 VRMA 的人体骨骼旋转和髋部位移绑定到当前 VRM 角色，支持原包使用的 16 位归一化四元数。
- `MusicDance.java` 在乐句边界选择舞步，使用约 350 毫秒的姿势混合衔接动作。切换角色时把当前舞步绑定到新角色，继续跟随播放时钟。
- `ViewingInput.java` 把 MediaPipe 的人脸位置和旋转传感器数据转换为观察角度。
- `AvatarFace.java` 根据骨骼、表情通道和本机声音播放实现眼神、眨眼和口型。低内存设备只保留实际使用的表情目标。

项目的角色源文件位于 `app/src/main/assets/models`，BlazeFace 模型许可在 `app/src/main/assets/face`。
