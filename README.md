# IEC 60870-5-101/104 报文解析（Android 版）

将原 Python 解析工具 [stbcx001/iec101-104-parser](https://github.com/stbcx001/iec101-104-parser) 移植为原生 Android APK。
解析核心继续复用原仓库的 Python 引擎（HTML 报告、协议解析、点表读取、CSV 导出），
Android 端通过 Chaquopy 内嵌 Python 3.11 运行时，Java 层只负责界面与文件交互。

- 包名：`com.iec101104.parser`
- 版本：1.0（versionCode 1）
- 最低系统：Android 7.0（API 24）
- 目标系统：Android 13（targetSdk 33）
- CPU 架构：`arm64-v8a`、`armeabi-v7a`

---

## 功能特性

### 首页
- **默认内置 7 份点表**：`2023DTU`、`2023深度融合FTU`、`2024DTU`、`2024深度融合FTU`、`2026FTU统一`、`FTU-202006`、`FTU202006`，首次启动自动释放到应用私有目录。
- **操作流程**：选择点表 → 选择报文文件（可多选）→ 自动开始解析 → 跳转结果页。
- **默认全量解析**：包含链路帧 / 心跳帧（`TESTFR` 等）、全部报文类别、不限制信息体数量。
- **右上角菜单**：
  - 添加点表：从文件选择器导入 `.xlsx` 点表，保存到应用点表目录。
  - 删除点表：自定义勾选对话框，可多选删除；内置点表删除后不会自动恢复（记录在 `SharedPreferences` 的 `deleted_tables` 中）。
  - 点表格式模板：查看内置模板文件夹（与仓库 `模板/` 文件夹一致，共 12 个文件），点击可复制到应用下载目录。
- **上次解析结果**：分段卡片提供三个入口：
  - 查看上次解析结果
  - 导出 HTML（系统保存界面选择位置与文件名）
  - 导出 CSV（系统保存界面选择位置与文件名）
- **界面风格**：Material 3 Expressive（参考 KernelSU 的 Material 3 视觉语言）——淡蓝灰底、近白圆角卡片、大号左对齐标题、分段列表。

### 结果页
- 新页面全屏 WebView 展示原 HTML 引擎生成的单文件报告，**无标题栏**，右下角悬浮按钮返回，支持系统返回键。
- **筛选工具栏**：
  - 时间范围（`datetime-local`，可直接键盘输入）
  - 报文类型多选（遥信 / 遥测 / 遥控 / SOE / 故障事件 / 总召唤 / 电能量 / 定值 / 时钟同步 / 初始化 / 文件传输 / 其他 / 链路帧），默认全选
  - 全选 / 反选 / 重置，实时显示「显示 X / 共 Y 帧」
  - 页内筛选仅影响显示，底部统计始终为整份报文
- **移动端适配**：
  - 页面输入控件、字体随窄屏收紧
  - 长报文自动换行（`pre-wrap` + `overflow-wrap:anywhere`）
  - **工具栏下滑自动隐藏**，隐藏后顶部残留「▾ 筛选」小把手，点击或上滑可重新呼出，回到顶部自动展开
  - 长报告性能优化：整份报告数据放入页面内 JSON，DOM 仅分块渲染当前可见附近的 120 条记录（滚动接近底部自动追加），筛选时重新计算并只重绘首屏；工具栏/把手使用合成层动画；滚动事件 `requestAnimationFrame` 节流且仅在状态变化时切换 class
- 支持多文件合并报告，文件头/帧按文件归属显示或隐藏。

### 其他
- 全局崩溃捕获页（`CrashActivity`），异常时直接显示堆栈便于排查。
- 完全离线可用，不依赖网络与外部资源。

---

## 技术架构

```
Java (Android View / Material 3)
  ├── MainActivity      首页：点表管理、文件选择、解析任务、导出
  ├── ResultActivity    结果页：WebView 展示 HTML 报告
  ├── TemplatesActivity 模板列表与复制
  ├── CrashActivity     崩溃兜底页
  ├── ParserApp         继承 Chaquopy PyApplication（自动初始化 AndroidPlatform）
  └── iec_bridge.py     Python 桥接：parse_files() / probe_table()
         │
         ▼
原仓库 Python 引擎（app/）
  ├── engine.py         解析调度、HTML/CSV/TXT/日志生成（已做移动端样式与性能改造）
  ├── pointtable.py     .xlsx 点表读取
  ├── xlsx.py           轻量 xlsx 解析（无第三方依赖）
  └── protocol/         IEC 101/104 帧、ASDU、时标、厂商扩展
```

数据流：

1. 首页读取 `files/点表/*.xlsx`，点击「选择文件并开始解析」后用 `ACTION_OPEN_DOCUMENT` 选择报文，复制到 `cache/input/`。
2. 后台 `AsyncTask` 调用 `Python.getInstance().getModule("iec_bridge").parse_files(table, inputs, outDir)`。
3. 桥接层调用原引擎生成 `outDir/result.html`、`result.txt`、`result.csv`、`parse_log.txt`，返回 JSON 统计。
4. 首页保存 HTML/CSV 路径，跳转 `ResultActivity` 用 WebView 以 `file://` 加载 `result.html`。

---

## 目录结构（源码包）

```
IEC101-104-Android/
├── README.md
└── android/
    ├── build.gradle                   根构建脚本（AGP 8.3.2 + Chaquopy 17.2.0）
    ├── settings.gradle
    ├── gradle.properties
    ├── local.properties.example       复制为 local.properties 并填写 SDK 路径
    ├── .gitignore
    └── app/
        ├── build.gradle               应用模块：compileSdk 36 / minSdk 24 / targetSdk 33
        ├── proguard-rules.pro
        └── src/main/
            ├── AndroidManifest.xml
            ├── java/com/iec101104/parser/
            │   ├── MainActivity.java
            │   ├── ResultActivity.java
            │   ├── TemplatesActivity.java
            │   ├── CrashActivity.java
            │   └── ParserApp.java
            ├── python/
            │   ├── iec_bridge.py      Java ↔ Python 桥接
            │   └── app/               原仓库 Python 引擎（含 protocol/ 子模块）
            ├── assets/
            │   ├── tables/            内置 7 份点表（.xlsx）
            │   └── templates/         内置 12 个模板文件（.xlsx / .devtpl）
            └── res/                   布局、颜色、主题、图标、菜单
```

---

## 构建说明

### 环境要求
- JDK 17
- Gradle 8.7（或兼容版本）
- Android SDK：需安装平台 `android-36` 与对应 build-tools
- 首次构建需要联网下载 Gradle 依赖（AGP 8.3.2、Chaquopy 17.2.0、appcompat 1.7.0、material 1.12.0 及对应 Python 3.11 运行包）

### 构建步骤

1. 配置 SDK 路径：
   ```bash
   cd android
   cp local.properties.example local.properties
   # 编辑 local.properties，将 sdk.dir 改为本机 Android SDK 路径
   ```
2. 执行构建（Windows 示例）：
   ```bat
   set JAVA_HOME=D:\path\to\jdk-17
   set GRADLE_USER_HOME=D:\path\to\gradle-home
   D:\path\to\gradle-8.7\bin\gradle.bat -p android assembleRelease --no-daemon
   ```
   Linux / macOS：
   ```bash
   export JAVA_HOME=/path/to/jdk-17
   ./gradlew -p android assembleRelease
   ```
3. 产物路径：
   ```
   android/app/build/outputs/apk/release/app-release.apk
   ```

> 说明：当前 `release` 构建使用 Android 默认 debug 签名，可直接安装测试；如需上架应用商店，请在 `android/app/build.gradle` 中配置正式签名。

### Chaquopy 注意事项
- 必须使用 Python 3.11（`python { version "3.11" }`）。
- `ParserApp` 必须继承 `com.chaquo.python.android.PyApplication`（或显式 `Python.start(new AndroidPlatform(context))`），
  否则启动会抛出 `Cannot use GenericPlatform on Android` 并闪退。
- Chaquopy 会在构建时把 `src/main/python` 下的源码编译进 `assets/chaquopy/app.imy` 并打包对应 ABI 的 `libpython`。

---

## 关键实现说明

### 1. Python 桥接（`python/iec_bridge.py`）
- `parse_files(table_path, input_paths, out_dir)`：返回 UTF-8 JSON 字符串，包含 `html` / `csv` / `txt` / `log` 路径、
  帧数、信息体数、错误数、告警数、点表名称与文件列表。
- 默认选项：`show_link_frames=True`、`categories=set(FILTER_KEYS)`、`max_frames=0`、`max_objects=0`，即全量解析含心跳/链路帧。
- `probe_table(path)`：检查点表可用性与点数。

### 2. HTML 报告改造（`python/app/engine.py`）
- 正文由 `white-space: pre` 改为 `pre-wrap`，配合 `overflow-wrap:anywhere` 让长报文在手机屏宽内换行。
- 工具栏和呼出把手改为固定定位、合成层动画（`translate3d` + `will-change`）。
- **分块按需渲染**：整份报告的所有记录（文件头 / 帧 / 间隔）放在 `<script id="tf-data" type="application/json">` 中，
  页面启动时只把前 120 条记录渲染进 DOM，滚动到距底部约 1200px 时再追加下一块；总 DOM 节点从约 5 万降到约 600。
- 筛选（时间范围 / 报文类型）只遍历内存数组重新计算可见列表，然后清空列表容器并只渲染首屏 120 条，不再对 1 万+ 区块做样式改写，
  因此首次筛选操作也能立即响应。
- 滚动监听采用 `requestAnimationFrame` 节流，仅当显隐状态变化时切换 class。
- 筛选逻辑、统计、颜色图例与桌面版保持一致。

### 3. 删除点表对话框
- 系统 `AlertDialog.setMultiChoiceItems` 在目标设备的主题下会把列表项渲染为空白，导致无法勾选。
- 已改为自定义布局：`dialog_delete_table.xml`（ListView）+ `item_delete_table.xml`（CheckBox + 名称），整行点击切换勾选，删除时同步写入 `deleted_tables`，内置点表不会在下次启动被重新复制。

### 4. 导入与导出
- 添加点表、选择报文均直接使用 `Intent.ACTION_OPEN_DOCUMENT`（不再额外包 `Intent.createChooser`），统一走系统默认文件选择器（在小米设备上为小米文件管理器）。
- 导出 HTML / CSV 使用 `Intent.ACTION_CREATE_DOCUMENT`，由用户选择保存位置与文件名，默认文件名形如：
  `IEC101_104解析结果_yyyyMMdd_HHmmss.html` / `.csv`。

### 5. 缓存管理
- 每次解析的输出（`result.html` / `result.csv` / `result.txt` / `parse_log.txt`）保存在应用 `cacheDir/report_<时间戳>/`。
- 应用启动时与每次解析成功后自动清理：只保留「上次解析结果」对应的最新报告目录，删除其余历史 `report_*` 目录；
  临时输入文件（`cacheDir/input/`）在选文件前和解析结束后清空；解析失败时同时删除本次空报告目录与临时输入，缓存不会无限累积。

### 6. 崩溃兜底
- `ParserApp` 安装 `UncaughtExceptionHandler`，捕获异常后启动 `CrashActivity` 显示堆栈。
- `CrashActivity` 使用平台 `CrashTheme`，避免依赖 Material 主题造成二次崩溃。

---

## 使用方式

1. 安装 `app-release.apk`。
2. 首页「选择点表」下拉列表中选择点表（默认已内置 7 份）。
3. 点击「选择文件并开始解析」，在文件选择器中选中一个或多个报文文件（`.log/.txt` 等，按内容自动识别 101/104）。
4. 解析完成后自动进入结果页，页面顶部筛选工具栏可调整时间范围和报文类型；向下滚动时工具栏自动隐藏，屏幕顶部会出现「▾ 筛选」呼出把手，点击即可重新展开。
5. 返回首页后，「上次解析结果」区域可查看报告、导出 HTML 或导出 CSV。
6. 右上角三点菜单可添加点表、删除点表、查看点表格式模板。

---

## 上游与致谢

- 原项目：[stbcx001/iec101-104-parser](https://github.com/stbcx001/iec101-104-parser)
- `android/app/src/main/python/app/` 下的协议解析引擎、点表读取与报告生成代码来自上游仓库，并做了 Android/移动端适配（HTML 样式、滚动性能、桥接入口）。
- 界面参考 KernelSU（Material 3 Expressive）的视觉语言自行在 Android View 体系下实现，未引入 Compose。

## 更新记录

- v1.0：完成 Android 化移植、内置点表与模板、全量解析、HTML 筛选工具栏自动隐藏与呼出把手、结果页、点表增删与模板查看、崩溃兜底。
- v1.0 后续修订：
  - 界面改为 Material 3 Expressive（参考 KernelSU 观感），加入导出 HTML / CSV。
  - 优化筛选工具栏显隐性能与长列表滚动性能。
  - 统一文件选择器行为；修复删除点表对话框为空的问题。
- v1.1（协议引擎 2.3.0）：
  - 修复 IEC 104 U 帧功能码取字节错误（原先取到 `ctrl[2]` 恒为 0，STARTDT/STOPDT/TESTFR 全部显示“未定义功能 00”，现按 `ctrl[0]` 正确识别）。
  - 修复 IEC 101 TI=64（C_BO_TA_1，带 CP56 时标 32 比特串命令）元素长度（12→11）与 CP56 时标解码。
  - 新增 101/104 厂商扩展类型解析：0xC8 切换定值区、0xCC 召唤任务、0xCD 召唤点、0xD0 召唤事件。
  - 101 固定帧新增厂商登录帧 `10 C7 IDlo IDhi CS 16` 识别，显示设备 ID。
  - 104 I 帧长度下限校验（L<6 的畸形 I 帧不再被误识别）。
  - 解析性能优化：时间戳快速解析（不再逐行 `strptime`）、十六进制 token 单次扫描、帧扫描按启动字符跳转、帧 HEX 输出使用 `bytes.hex(" ")`；7 个现场 `.fes` 实测解析总耗时由约 1.30s 降至约 0.68s。
  - 新增 `tests/test_protocol.py`，覆盖 101/104 帧提取、布局校准、链路层、厂商类型与性能相关辅助函数。
