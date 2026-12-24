# 水印相机 Watermark Camera

一款轻量级安卓水印相机，面向工程施工、现场巡检、验收留证场景。手写 Java、零第三方库，APK 仅约 58KB。

## 功能

- 打开即全屏相机预览（Camera2），双指缩放，闪光灯 / 前后镜头切换
- 拍照自动烧录水印：项目、单位/拍摄人、时间、地点、GPS 经纬度与精度（可选海拔、备注）
- 地点自动定位解析，也可手动填写、保存常用地点一键选（室内/地下室适用）
- 多套水印模板保存与一键切换
- 拍完动画：成品图缩小飞入相册按钮
- 内置相册：左右滑动切换、修改水印（基于无水印原图重新烧录）、长按多选批量分享 / 导出 ZIP / 删除
- 横竖屏自适应布局，快门触摸即拍，约 1200 万像素快速出片
- 照片存入系统相册 `Pictures/水印相机`，EXIF 写入时间与 GPS

## 构建

无 Gradle 依赖，用 Android SDK build-tools 手工构建：

```bash
# 需要 JDK 17 与 Android SDK（platform android-34, build-tools 34.0.0）
# build.sh 中的 SDK/JDK 路径按本机环境修改
bash build.sh
```

签名使用本地 `debug.keystore`（未随仓库分发，自行生成即可）：

```bash
keytool -genkeypair -keystore debug.keystore -alias androiddebugkey \
  -keyalg RSA -keysize 2048 -validity 10000 \
  -storepass android -keypass android -dname "CN=Android Debug"
```

图标由 `make_icons.py`（Pillow）生成，产物为 `res/drawable-xxxhdpi/ic_launcher.png`。

## 说明

- 包名：`com.tianwang.watermarkcam`，minSdk 26，targetSdk 34
- 权限：相机、精确/粗略位置（仅用于水印与 EXIF）
- 无网络请求、无广告、无统计
