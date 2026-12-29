你要在现有项目 ~/workspace/yianshifa-apk/ 上把安卓 App「以案释法」从 v1.0 修改到 v1.1，并打包出可安装 APK。不要问问题，直接读现有源码、改代码、构建、验证，失败就自己修到成功。

## 现有项目（先读懂再改，不要重写整个 App）
- 源码 ~/workspace/yianshifa-apk/project/src/com/theo/yianshifa/：MainActivity.java、CaseItem.java、CaseStore.java、DocxExporter.java、PdfExporter.java、ExportManager.java、FileProviderLite.java
- AndroidManifest.xml、res/、assets/cases.json（22 个官方案例，保留不动）
- 构建脚本 ~/workspace/yianshifa-apk/build_yianshifa.py，运行它产出 ~/workspace/yianshifa-apk/以案释法.apk
- 工具链 ~/workspace/android-build/（jdk17、sdk/build-tools/android-14、sdk/platforms/android-34/android.jar、签名 keystore ~/workspace/android-build/app/build/debug.keystore 密码 android 别名 androiddebugkey）。不要修改 android-build 里的任何文件，不要下载 SDK，不要用 Gradle/Maven，不要引入任何第三方库，原生 Java、界面用代码写、全中文。
- 包名 com.theo.yianshifa 不变，同签名覆盖安装；versionCode 改 2，versionName 改 1.1（Manifest 和构建脚本里涉及版本号的地方同步改）；minSdk 26，targetSdk 34。

## 原有功能必须不退化
22 案内置、分类筛选（全部/违法建设/违法用地/刑事入罪/通报督办/公益诉讼）+ 省份下拉 + 关键词搜索、每案下方「引用条例」区逐条列、每案下载 Word/PDF 到 Download/YiAnShiFa、打开自动拉远程 cases.json、拉不到用内置/缓存并中文提示、来源链接点开原文。

## 新增功能 1：添加我的案例——上传文件自动识别，不填表
- 主界面加「添加案例」按钮（和刷新按钮并排或顶部区域，布局自己安排但要显眼）。点开后只有一个上传入口：用系统文件选择器（Intent ACTION_OPEN_DOCUMENT，类型覆盖 docx/pdf/txt/图片）选文件。不要让用户先填表单。
- 抽文字（纯 Java，无第三方库）：
  - .docx：ZipInputStream 解 zip，读 word/document.xml，解析 w:t 文本并按段落换行。
  - .txt：直接读，UTF-8 优先，失败试 GBK。
  - .pdf：尽力抽文字层——读文件字节，找 stream...endstream，FlateDecode 的用 Inflater 解压，从 Tj/TJ 操作符里提取字符串（含十六进制字符串尽量处理）。抽不到足够文字就判定为扫描版。
  - 图片和扫描版 PDF：识别不了，中文提示「这个文件识别不了（扫描件/图片），可以一键分享发给 Somi 处理」，并提供「分享这个文件」按钮调系统分享菜单把原文件发出去。
- 抽到文字后自动拆字段（关键词/正则启发式，拆不准没关系，下一步可改）：
  - 标题：取第一行非空且长度合适的文字，或含「案例/处罚/决定」字样的行。
  - 地区/省份：正则匹配省/市/区/县地名，省份取「XX省/XX自治区/XX市（直辖市）」。
  - 时间：正则提取日期（YYYY年M月D日、YYYY-MM-DD 等），拼成 timeText。
  - 分类：含「违法用地/非法占地/占用土地/耕地」判违法用地；含「违法建设/规划许可/城乡规划」判违法建设；都含取出现多的；刑事/判刑加「刑事入罪」标签。
  - 案情：全文主体段落（去掉标题行后的主要文字，截取合理长度）。
  - 法律依据：含「违反/依据/处罚」的句子拼接。
  - 引用条例：正则提取所有《…》第X条（第X款），逐条去重编号列入 citations 字段，和官方案例格式一致。
  - 处理结果：含「罚款/拆除/没收/责令/判处」的句子，罚款金额要保留。
  - 释法要点：取含「要点/启示/注意」的句子，没有就取标题或第一句。
  - 来源链接：正则提取 http/https URL。
- 识别结果页：把拆好的字段逐项展示在可编辑文本框里（标题、地区、省份、时间、分类、案情、法律依据、引用条例、处理结果、释法要点、来源链接），用户看一眼可改，点「保存案例」入库；点取消放弃。不要在上传前要求填任何东西。
- 附件原件：上传的原文件复制存到 App 本地目录（getFilesDir 下 attachments/），案例记录附件文件名；案例详情里显示附件名，点击用系统应用打开（FileProviderLite 给 Uri，MIME 按扩展名，带 FLAG_GRANT_READ_URI_PERMISSION）。

## 新增功能 2：我的案例本地持久化
- 我的案例存应用目录 JSON 文件（如 getFilesDir/my_cases.json），字段与 CaseItem 一致加附件信息；覆盖安装不丢。
- 列表里与官方案例一起显示，卡片标「我的案例」徽标；筛选/搜索同样作用于我的案例。
- 我的案例可编辑（进识别结果页同款编辑界面保存）、可删除（删除前确认弹窗，附件文件一并删）。
- 我的案例同样可单独下载 Word/PDF，内容含引用条例区和附件文件名。

## 新增功能 3：同步导出
- 主界面或我的案例区有「导出同步文件」按钮：把全部我的案例导出成 JSON 文件（含附件时打包成 zip：cases-sync.json + 附件文件），存 Download/YiAnShiFa，完成后弹窗「打开/分享」，分享调系统分享菜单发出去。
- 界面说明文字写清：「把同步文件发给 Somi，核实后会加进空间以案释法」。
- 没有我的案例时点导出给中文提示，不要崩溃。

## 新增功能 4：Word/PDF 下载后分享到其他 App
- 每案下载 Word/PDF 完成后的弹窗要有「打开」和「分享」两个按钮（加「知道了」关闭）。
- 分享：Intent ACTION_SEND，type 设正确 MIME（docx: application/vnd.openxmlformats-officedocument.wordprocessingml.document；pdf: application/pdf），EXTRA_STREAM 放 FileProviderLite 的 Uri，addFlags FLAG_GRANT_READ_URI_PERMISSION，用 Intent.createChooser 标题「分享到」，可发微信/WPS/QQ/邮箱。
- 案例卡片上如可行也给已下载文件的分享入口；做不到就只保证下载弹窗分享，不要因此改坏现有布局。
- 同步导出的分享同理（json: application/json，zip: application/zip）。

## 要求
- 所有文件读写/解析在后台线程或至少不卡死 UI；大文件给进度或提示；任何异常中文提示不崩溃。
- 新代码可分新文件（如 CaseImporter.java、MyCaseStore.java、ShareHelper.java），放在同一包下；改 MainActivity 等现有文件时保持原有功能。
- 写完运行 python3 ~/workspace/yianshifa-apk/build_yianshifa.py 构建，修到成功；最后用 apksigner verify 和 aapt dump badging 验证，报告 APK 路径、大小、包名、versionCode/versionName、minSdk。
- 不要修改 cases.json 的 22 个官方案例内容，不要改 android-build。
