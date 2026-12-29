你要在 ~/workspace/yianshifa-apk/ 把安卓 App「以案释法」从 v1.1 小改到 v1.2，支持旧版 .doc 文件上传自动识别。直接写代码、构建、验证，失败自己修，不要问问题。改动尽量小，其他功能不退化。

## 背景
Theo 真机上传市长热线旧系统 .doc 文件，App 提示「暂不支持旧版 .doc 格式」。旧系统文件多为 .doc（OLE Compound File V2，WPS/Word 生成），必须能上传自动识别，不要再拒绝 .doc。

## 环境
- 工具链 ~/workspace/android-build/，不要改里面任何文件，不要下载 SDK，不要 Gradle/Maven，不要第三方库，纯 Java。
- 现有源码 ~/workspace/yianshifa-apk/project/src/com/theo/yianshifa/，构建脚本 ~/workspace/yianshifa-apk/build_yianshifa.py，运行它产出 ~/workspace/yianshifa-apk/以案释法.apk。
- 包名 com.theo.yianshifa 不变，同签名覆盖安装，本地我的案例不丢。versionCode 改 3，versionName 改 1.2（AndroidManifest.xml 和 build 脚本注释/版本处同步）。

## 改动
1. CaseImporter.java 支持 .doc（后缀 .doc 或 MIME application/msword）：
   - 纯 Java 解析旧版 Word 二进制。至少实现启发式文本抽取：读全部字节，抽取 UTF-16LE 可打印文本段（中文、数字、字母、常用标点、空格、换行类分隔），过滤乱码、控制字符、字体名/样式名等噪声段，按段落拼接成正文。若能定位 OLE 目录里的 WordDocument 流并按 FIB 文本范围抽取更好，但启发式抽取达到正文可读即可。
   - 注意中文 .doc 正文通常是 UTF-16LE 存储；也要处理可能的压缩/8-bit 文本段（cp936/GBK 字节段）作为补充，避免漏正文。去重连续重复段。
   - 抽到文字后走现有 normalizeText / parseFields 自动拆字段（标题/地区/时间/分类/案情/法律依据/引用条例/处理结果/释法要点），识别结果可编辑保存，流程与 docx 一致。
   - 只有抽不到足够文字时才走 unrecognized 提示分享给 Somi，不要再出现「暂不支持旧版 .doc」。
   - 文件选择器 MIME 列表里确保包含 application/msword（CaseImportActivity 检查）。
2. CaseImportActivity 上传页文案改：支持 Word（.doc/.docx）、PDF、TXT、图片。其他提示文案里提到支持格式的地方同步改。
3. 其他功能不退化：22案内置、筛选/省份/搜索、引用条例区、下载 Word/PDF、分享、我的案例、导出同步、远程拉 cases.json。

## 测试样本
本机真实 .doc 样本：~/workspace/proactivity/wangnan-20261223/gongdan.doc（市长热线工单类，OLE V2）和 ~/workspace/proactivity/2026-12-15-haojing/sample.doc。写一个主机端小测试（可用 javac 编译 CaseImporter 相关类加 stub，或写等价的抽取逻辑测试脚本）验证 .doc 抽取出的正文是可读中文不是乱码，把抽取文本前几百字打印到构建日志/测试输出里。测试文件不要打进 APK。

## 完成标准
- 运行 python3 build_yianshifa.py 构建成功，apksigner verify 通过，aapt dump badging 显示 versionCode 3 / versionName 1.2 / 包名 com.theo.yianshifa / minSdk 26。
- 报告：改了哪些文件、.doc 抽取测试结果（样本名+抽取前几百字）、APK 路径大小。
