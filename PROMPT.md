你要在 ~/workspace/yianshifa-apk/ 开发安卓 App「以案释法」并打包可安装 APK。不要问问题，直接写代码、构建、验证，失败自己修，直到构建成功。

## 环境（已就绪，不要下载 SDK，不要 Gradle/Maven，不要第三方库）
- 工具链 ~/workspace/android-build/：jdk17、sdk/build-tools/android-14（aapt2/d8/zipalign/apksigner）、sdk/platforms/android-34/android.jar、签名 ~/workspace/android-build/app/build/debug.keystore（密码 android，别名 androiddebugkey）
- 参考 ~/workspace/weather-apk/build_weather.py 与 ~/workspace/video-downloader-apk/build_downloader.py 的构建模式，写 build_yianshifa.py 放 ~/workspace/yianshifa-apk/，运行产出 ~/workspace/yianshifa-apk/以案释法.apk
- 包名 com.theo.yianshifa，versionCode 1，versionName 1.0，minSdk 26，targetSdk 34（华为 P40 Pro 安卓10可装）
- 原生 Java，界面全部代码写，全中文。权限 INTERNET、ACCESS_NETWORK_STATE
- 不要修改 ~/workspace/android-build/ 和 ~/workspace/weather-apk/ 任何文件

## 数据
- ~/workspace/yianshifa-apk/cases.json 已有 22 个案例，格式 {"updated":"2026-12-29","cases":[{title,region,province,timeText,categories[],facts,law,citations[],result,keyPoint,sourceName,sourceUrl,sortKey}]}。把这份 cases.json 内置进 App（assets 或 raw 资源，构建脚本负责打包），没网也能看全部 22 案。
- App 每次打开后台拉取 https://raw.githubusercontent.com/t846949751/yianshifa-data/main/cases.json （加时间戳防缓存），拉到且案例数>=内置数就用新数据并缓存到应用私有目录，顶部显示「数据更新：<updated>，共N案」；拉不到/解析失败用缓存或内置，顶部中文提示「暂无新数据，显示内置案例」，不崩溃。另设「刷新案例」按钮手动拉取。拉到新数据后若 updated 是今天且有新增，提示「今日有新案例」；否则显示最新更新日期即可。

## 界面与功能
- 顶部标题「以案释法」，副标题显示数据更新日期和案例总数
- 筛选行：全部/违法建设/违法用地/刑事入罪/通报督办/公益诉讼（categories 包含即命中）；省份下拉（从数据动态生成，含「全部省份」）；搜索框按标题/地区/案情/法条关键词过滤
- 案例卡片列表（ScrollView+LinearLayout 即可，不要 RecyclerView 依赖）：标题、分类标签、地区、时间、释法要点；点卡片展开/进入详情显示全部：案情、法律依据、处理结果、释法要点、来源名称，点来源链接用浏览器打开 sourceUrl
- 每个案例下方单独「引用条例」区：把 citations 数组逐条编号列清（如《城乡规划法》第四十条），不要只埋在法律依据段落里；citations 缺失时从 law 字段提取《…》第X条
- 每个案例有「下载Word」「下载PDF」按钮：
  - 生成该案例 .docx 和 .pdf，内容齐全：标题、地区、时间、分类、案情、法律依据、引用条例（逐条）、处理结果、释法要点、来源名称+链接
  - PDF 用 Android 自带 android.graphics.pdf.PdfDocument 手工绘制分页（A4，中文换行，标题加粗大字号，各小节标题+正文，页脚页码）
  - docx 手写最小可用结构：zip 内含 [Content_Types].xml、_rels/.rels、word/document.xml（标题段落加粗大字号，各小节标题+正文段落，XML 转义），用 java.util.zip.ZipOutputStream
  - 文件名用案例标题清理非法字符（/ \ : * ? " < > | 换下划线，截断60字）+ .docx/.pdf
  - 存到 Download/YiAnShiFa 目录：安卓10用 MediaStore（RELATIVE_PATH=Download/YiAnShiFa，mime 分别为 application/vnd.openxmlformats-officedocument.wordprocessingml.document 和 application/pdf），失败回退应用专属外部目录；保存成功 Toast 显示路径，并弹窗提供「打开」「分享」：打开用 Intent VIEW + FileProvider 或 MediaStore Uri 授权，分享用 ACTION_SEND。注意 FileProvider 需要 provider 配置和 xml 路径文件，写进 Manifest 和 res/xml
  - 生成失败中文提示，不崩溃
- 所有网络在后台线程，UI 不卡

## 要求
- 代码分文件放 project/src 下（MainActivity、数据解析、Word/PDF导出等），不要全塞一个文件
- 写完运行 python3 build_yianshifa.py，修到成功；最后 apksigner verify + aapt dump badging 验证，报告 APK 路径、大小、包名、版本、minSdk
