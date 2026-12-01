# ThinkSmart 蓝发角色展舱

面向 800 × 1280 竖屏 Android 设备的全身角色原型。前置相机估计观看者的位置，应用据此移动三维相机，用偏轴投影保持展舱开口稳定。触摸角色可播放挥手、眨眼、微笑和转身。

![混元角色原版与面部修订、左右视角及展舱全身图](outputs/hunyuan-face-v2/review.jpg)

## 折光舱 Filament 2.8.0

[Android 原生项目与构建说明](work/prism-filament/README.md) 包含白色展箱、内置 VRM、MediaPipe 人脸跟踪、长按唤出的暖橙菜单和本地音乐跟拍舞蹈。菜单与舞蹈已在 800 × 1280 的 ThinkView Smart 上验证。

## 初版原型

| 内容 | 文件 |
| --- | --- |
| 带角色、骨架、动作、灯光和展舱的 Blender 4.5 工程 | [chamber-motion.blend](outputs/hunyuan-motion/chamber-motion.blend) |
| 带蒙皮及动画的独立角色 | [character-motion.glb](outputs/hunyuan-motion/character-motion.glb) |
| 挥手和整圈转身的 Blender 渲染 | [动作视频](outputs/hunyuan-motion/greeting-turn.mp4) |
| 表情和动作定格 | [眨眼](outputs/hunyuan-motion/blink.png) · [微笑](outputs/hunyuan-motion/smile.png) · [挥手](outputs/hunyuan-motion/wave.png) · [转身背面](outputs/hunyuan-motion/turn-back.png) |
| 七张角色设计图 | [总览](outputs/character-design-overview.jpg) · [设计原图](outputs/character-design/) |
| Android 原型 | [下载测试 APK](https://github.com/dodola/thinksmart-hologram/releases/download/v0.1.0/thinksmart-hologram.apk) · [源代码](work/android/project/) · [模拟器截图](outputs/android-emulator.png) |

在 Blender 中打开工程，按空格播放第 1 至 150 帧。右手的手指仍保留混元生成时的形状，当前挥手通过肩、肘和腕部骨骼驱动。

## Android 验证进度

APK 已在 Android 14、800 × 1280 模拟器上安装并启动。已确认展舱和角色载入、前摄开启，运行时识别到一个动画片段和两个眼睑控制。ThinkSmart 真机上的人脸跟踪方向、持续帧率和端到端延迟尚待测量。

进入展舱后，可拖动屏幕检查视差，或点击右上角「控制」开启相机。面向屏幕时点击「校准中心」可设置中性视角。应用在本地处理摄像头数据。

## 源码与构建

- [角色面部修订](work/face2/) 和 [动作绑定脚本](work/anim2/) 记录 Blender 处理流程。
- [安卓源码和打包脚本](work/android/project/) 包含可直接打包的网页资源、轻量角色 GLB 和展舱模型。[原始渲染代码](work/android/project/viewer/main.js) 使用 Three.js。
- 在 Linux 上准备 JDK、Android SDK Platform 35、Build Tools 35.0.1 和 zip。构建脚本会在本地生成调试签名。

```sh
export ANDROID_SDK_ROOT=/path/to/Android/Sdk
bash work/android/project/build.sh
```

生成的 APK 位于 `work/android/project/build/chamber.apk`。

## 历史版本

[v0.1.0 发布附件](https://github.com/dodola/thinksmart-hologram/releases/tag/v0.1.0) 保存了混元原始模型、静态修脸工程、早期 Blender 原型和设计图压缩包，以及附件的 SHA-256 校验清单。原始模型和早期版本可用于比较，当前动作开发从上表的 Blender 工程继续。
