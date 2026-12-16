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

- Python 3.8+（建议使用较新的 Python 3 版本；已验证 Python 3.14）
- PyInstaller（已验证 6.22.1），可执行 `python -m pip install -r requirements-build.txt` 安装
- `ffmpeg.exe` 和 `ffprobe.exe`：需要 Windows 静态构建版本，放入 `dist\` 目录（`video_batch_tool.spec` 会从该目录读取并嵌入 exe）
  - 方式一：在项目根目录运行 `powershell -ExecutionPolicy Bypass -File .\fetch_ffmpeg.ps1`，脚本会从 gyan.dev 下载 ffmpeg release essentials 包并解压到 `dist\`（当前作者本机 exe 使用 ffmpeg 9.0.1 essentials build 打包验证；脚本获取到的是 gyan.dev 当前最新版本，实测可下载到 ffmpeg 9.1 essentials build）
  - 方式二：自行准备 `ffmpeg.exe`、`ffprobe.exe` 并放入 `dist\`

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
- 项目已内置 Gradle Wrapper（Gradle 8.11.1），不需要单独安装 Gradle；首次运行会自动下载 Gradle 发行包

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
.\gradlew.bat assembleRelease
```

Linux / macOS 使用 `./gradlew assembleRelease`。

> Windows 注意：建议将仓库克隆到不含 `&` 的路径（例如 `D:\src\media-timestamp-batch`），否则 `gradlew.bat` 可能因批处理脚本对 `&` 的解析问题报错；如当前路径含有 `&`，可创建一个纯英文路径的目录联接（junction）后从该路径构建。

输出文件：`android\app\build\outputs\apk\release\app-release.apk`。

运行 Android 单元测试（黄金用例）：

```powershell
cd android
.\gradlew.bat testReleaseUnitTest
```

Android 工程内的相关资源：

- 字体：`android/app/src/main/assets/fonts/`
- 预编译 arm64 原生库：`android/app/src/main/jniLibs/arm64-v8a/libffmpeg.so`、`libffprobe.so`
- 原生库交叉编译脚本：`android/ffmpeg-build/`（FFmpeg、x264、x265、libwebp、freetype 等源码包需按脚本重新下载，不随仓库提交）
- 单元测试：`android/app/src/test/` 与 `android/golden/gen_golden.py`

## 发布到 GitHub Releases

仓库直接克隆不包含成品 exe 与大型 ffmpeg/ffprobe 二进制；发布时请将以下文件上传到 GitHub Releases：

- Windows：`dist\video_batch_tool.exe`
- Android：最新构建的 APK（建议使用清晰可识别的文件名）