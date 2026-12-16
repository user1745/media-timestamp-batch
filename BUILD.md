# 从源码构建

本仓库包含两套应用源码：

- **Windows 版**：项目根目录的 `video_batch_tool.py`（Python + Tkinter），使用 `video_batch_tool.spec` 通过 PyInstaller 打包为单文件 exe。
- **Android 版**：`android/` 目录（原生 Kotlin + Gradle），包名 `com.dongjianxue.tsbatch`，支持 Android 8.0+（minSdk 26），仅 `arm64-v8a`。

## 仓库中没有提交的文件

以下文件/目录体积较大或属于生成物、缓存、本地私有配置，已通过 `.gitignore` 排除：

- `dist/` 中的 `ffmpeg.exe`、`ffprobe.exe`、`video_batch_tool.exe`（约 285 MB；成品 exe 发布在 GitHub Releases）
- `build/`、`__pycache__/`
- Android 的 `.gradle/`、`.kotlin/`、`build/`、`local.properties`
- Android 签名文件 `android/keystore/`、`android/keystore.properties`
- `android/ffmpeg-build/src/` 中下载的第三方源码包与构建日志

## Windows 单文件 exe

环境要求：

- Python 3.8+（建议使用较新的 Python 3 版本）
- PyInstaller（项目使用 6.22 打包验证）
- `ffmpeg.exe` 和 `ffprobe.exe`：需要自行准备可用的 Windows 版本，放入 `dist\` 目录（`video_batch_tool.spec` 会从该目录读取并嵌入 exe）

字体文件已随仓库放在项目根目录：

- `（0无短竖）凤凰点阵体VonwaonBitmap16px.ttf`
- `（0有短竖）凤凰点阵体VonwaonBitmap16px.ttf`

打包命令（在项目根目录执行）：

```powershell
python -m PyInstaller --noconfirm --distpath dist --workpath build video_batch_tool.spec
```

输出文件：`dist\video_batch_tool.exe`。

注意：如果 `dist\video_batch_tool.exe` 正在运行，需要先关闭程序后再覆盖；也可以直接运行源码调试：

```powershell
python video_batch_tool.py
```

## Android APK

环境要求：

- JDK 17
- Android SDK：`compileSdk = 36`、`buildToolsVersion = "36.0.0"`
- Gradle 8.11.1（项目使用该版本验证）

配置步骤：

1. 设置 `JAVA_HOME`、`ANDROID_HOME`（或 `ANDROID_SDK_ROOT`）指向本机安装目录。
2. 复制 `android/local.properties.example` 为 `android/local.properties`，填写本机 SDK 路径（该文件不提交）。
3. **签名配置**（不提交到仓库）：
   - 将自己的签名文件放到 `android/keystore/tsbatch.jks`；
   - 复制 `android/keystore.properties.example` 为 `android/keystore.properties` 并填写 `storePassword`、`keyPassword` 等；
   - 也可以使用环境变量 `TSBATCH_KEYSTORE_PASSWORD`、`TSBATCH_KEY_ALIAS`、`TSBATCH_KEY_PASSWORD`。
   - 如果没有配置签名文件，`release` 构建输出未签名 APK，可改用 `assembleDebug` 生成可安装的调试包。

编译命令：

```powershell
cd android
gradle assembleRelease
```

（也可以使用本机 Gradle 8.11.1 的完整路径调用 `gradle.bat`。）

输出文件：`android\app\build\outputs\apk\release\app-release.apk`。

Android 工程内的相关资源：

- 字体：`android/app/src/main/assets/fonts/`
- 预编译 arm64 原生库：`android/app/src/main/jniLibs/arm64-v8a/libffmpeg.so`、`libffprobe.so`
- 原生库交叉编译脚本：`android/ffmpeg-build/`（FFmpeg、x264、x265、libwebp、freetype 等源码包需按脚本重新下载，不随仓库提交）
- 单元测试：`android/app/src/test/` 与 `android/golden/gen_golden.py`

## 发布到 GitHub Releases

仓库直接克隆不包含成品 exe 与大型 ffmpeg/ffprobe 二进制；发布时请将以下文件上传到 GitHub Releases：

- Windows：`dist\video_batch_tool.exe`
- Android：最新构建的 APK（建议使用清晰可识别的文件名）