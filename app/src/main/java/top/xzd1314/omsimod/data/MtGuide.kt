// SPDX-License-Identifier: AGPL-3.0-only
package top.xzd1314.omsimod.data

/**
 * Text shipped inside every exported ZIP plus the wording reused by the UI.
 * MT Manager is the reference file manager: it unzips without dropping nested
 * folders and lets the user pick the text encoding, which keeps drivers.txt
 * readable by openOMSI.
 */
object MtGuide {

    const val CONTENT_ROOT = "/storage/emulated/0/openOMSI/OMSI 2"

    val steps = listOf(
        "在 MT 打开「下载/omsipmxtool」里本角色的 -MT.zip，长按选择解压到 内部存储/openOMSI/OMSI 2，覆盖同名目录。",
        "进入 maps/<地图名>/drivers.txt，在第一行插入 Humans/OMSIMod_<编号>/driver.hum（压缩包内 drivers-追加行.txt 可直接复制）。",
        "保存时保持原编码：UTF-8 就存 UTF-8，原来带 BOM 就不要去掉；MT 编辑器顶部可切换编码。",
        "地图的 drivers.txt 只是列表，不要删掉其他行——AI 车辆也从这里抽司机。",
        "从最近任务里彻底划掉 openOMSI 再启动，进入该地图检查是否刷出本角色。",
        "要撤回时删掉新增的那一行，或回到本应用「游戏」页点“恢复原司机”。",
    )

    fun files(entry: LibraryEntry): Map<String, String> = mapOf(
        "MT管理器-安装说明.txt" to manual(entry),
        "drivers-追加行.txt" to "Humans/${entry.character}/driver.hum\r\n",
    )

    private fun manual(entry: LibraryEntry): String = """
        omsipmxtool 手机版 · MT 管理器安装与修改说明
        ============================================

        人物：${entry.character}
        来源：${entry.sourceName}
        身高：${"%.2f".format(entry.height)} m ｜ 网格 ${entry.meshes} 段 ｜ 贴图 ${entry.textures} 张

        一、目录对应（Android 版 openOMSI）
          内部存储/openOMSI/OMSI 2/        ← 内容根，MT 从这里开始
            Humans/                        ← 人物模型
            maps/<地图名>/drivers.txt      ← 每张地图的司机列表

        二、手动安装（推荐 MT）
          1. 在 MT 打开 下载/omsipmxtool/${entry.character}-MT.zip，
             长按 → 解压到 内部存储/openOMSI/OMSI 2，覆盖同名目录。
          2. 打开 maps/<地图名>/drivers.txt，在第一行插入：
               Humans/${entry.character}/driver.hum
             压缩包里的 drivers-追加行.txt 就是这一行，可直接复制。
          3. 保存时保持原编码：UTF-8 存 UTF-8，原文件带 BOM 就保留 BOM。
             不要存成 GBK / UTF-16，否则游戏读不到司机。
          4. 彻底退出 openOMSI 再从桌面启动，进入该地图验证。

        三、为什么优先适配 MT 管理器
          - 解压 ZIP 会保留 Humans/... 的层级，不会把文件摊平；
          - 文本编辑器可手动指定编码并保留 BOM，最不容易写坏 drivers.txt；
          - 可直接替换 textures/ 下的 TGA / DDS 贴图，支持批量重命名。
          其他文件管理器（系统「文件」、ES、Solid 等）也能用，但常常默认改写
          编码或丢掉 BOM，保存后司机列表解析失败，所以 MT 是适配最好的选择。

        四、修改这个人物
          - 贴图：textures/*.tga 或 *.dds，文件名必须与 model.cfg 里的引用一致；
          - 外观：model.cfg 与 driver.hum 内的链接值保持原样，改错会加载失败；
          - 身体部件显隐：bodytoggle.json 的分组对应转换时写入的可见性掩码，
            大改建议回到本应用重新转换，而不是手改；
          - 目录改名：Humans 下的目录名一改，drivers.txt 里的路径必须同步改。

        五、自检
          - 目录内应含 driver.hum、model.cfg、textures/；
          - drivers.txt 每行一个人物，空行会被忽略；
          - 出问题先删掉新增行，或在应用「游戏」页点“恢复原司机”。
    """.trimIndent() + "\r\n"
}