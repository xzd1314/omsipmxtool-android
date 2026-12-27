// SPDX-License-Identifier: AGPL-3.0-only
package top.xzd1314.omsimod.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import top.xzd1314.omsimod.core.ConversionException
import top.xzd1314.omsimod.core.ConversionRequest
import top.xzd1314.omsimod.core.ConversionResult
import top.xzd1314.omsimod.core.Exporter
import top.xzd1314.omsimod.core.Naming
import top.xzd1314.omsimod.core.Pmx
import top.xzd1314.omsimod.core.PmxMetadata
import top.xzd1314.omsimod.core.PmxModel
import top.xzd1314.omsimod.core.Rig
import top.xzd1314.omsimod.core.SpecialBody
import top.xzd1314.omsimod.data.Allowlist
import top.xzd1314.omsimod.data.GameMap
import top.xzd1314.omsimod.data.GameStore
import top.xzd1314.omsimod.data.Guard
import top.xzd1314.omsimod.data.Library
import top.xzd1314.omsimod.data.LibraryEntry
import top.xzd1314.omsimod.data.MtGuide
import top.xzd1314.omsimod.data.PublicExport
import top.xzd1314.omsimod.data.Saf
import top.xzd1314.omsimod.ui.components.PreviewBone
import java.io.File
import java.util.Locale

enum class Tab { CONVERT, MAPPING, LIBRARY, GAME, ABOUT }

data class RoleState(
    val role: String,
    val detected: String?,
    val automatic: String?,
    val error: String?,
    val overridden: Boolean,
)

data class ModelInfo(
    val fileName: String,
    val sourceName: String,
    val vertices: Int,
    val triangles: Int,
    val bones: Int,
    val materials: Int,
    val estimatedHeight: Double,
    val comment: String,
    val bonePoints: List<PreviewBone> = emptyList(),
)

data class UiState(
    val tab: Tab = Tab.CONVERT,
    val importDir: File? = null,
    val pmxFiles: List<File> = emptyList(),
    val selectedPmx: File? = null,
    val model: ModelInfo? = null,
    val name: String = "",
    val heightText: String = "",
    val estimatedHeight: Double = 0.0,
    val autoHeight: Boolean = true,
    val adaptThumbs: Boolean = true,
    val specialBody: Boolean = false,
    val roles: List<RoleState> = emptyList(),
    val bones: List<String> = emptyList(),
    val busy: Boolean = false,
    val progress: Float = 0f,
    val stage: String = "",
    val error: String? = null,
    val lastResult: ConversionResult? = null,
    val library: List<LibraryEntry> = emptyList(),
    val noticeText: String? = null,
    val startupNotice: Boolean = false,
    val snackbar: String? = null,
    val importedBytes: Long = 0,
    val importedFiles: Int = 0,
    val gameUri: Uri? = null,
    val gameRootName: String = "",
    val gameMaps: List<GameMap> = emptyList(),
    val selectedMaps: Set<String> = emptySet(),
    val gameBusy: Boolean = false,
    val gameMessage: String? = null,
    val selectedCharacterId: String? = null,
    val auth: Allowlist.State = Allowlist.State.OFFLINE,
    val authDetail: String = "",
    val deviceCode: String = "",
    val authDialog: Boolean = false,
    val authBusy: Boolean = false,
    val authChecked: Boolean = false,
    val singleImport: Boolean = false,
    val crashTrace: String? = null,
    val tampered: Boolean = false,
    val dynamicColor: Boolean = true,
    val rooted: Boolean = false,
)

val ROLE_LABELS: LinkedHashMap<String, String> = linkedMapOf(
    "hips" to "胯部 / 下半身",
    "torso" to "上身 / 脊柱",
    "head" to "头",
    "neck" to "颈",
    "left_thigh" to "左大腿",
    "right_thigh" to "右大腿",
    "left_shin" to "左小腿",
    "right_shin" to "右小腿",
    "left_arm" to "左上臂",
    "right_arm" to "右上臂",
    "left_elbow" to "左前臂",
    "right_elbow" to "右前臂",
    "left_hand" to "左手腕",
    "right_hand" to "右手腕",
)

class AppViewModel(application: Application) : AndroidViewModel(application) {

    private val library = Library(application)
    private val gameStore = GameStore(application)
    private val preferences = application.getSharedPreferences("omsimod", Context.MODE_PRIVATE)
    private var parsed: PmxModel? = null
    private var parsedPath: String? = null
    private var metadata: PmxMetadata? = null

    var state by mutableStateOf(UiState())
        private set

    init {
        val entries = library.load().sortedByDescending { it.createdAt }
        val root = gameStore.savedRoot()
        state = state.copy(
            library = entries,
            startupNotice = !preferences.getBoolean("startup_notice_v1", false),
            gameUri = root,
            gameRootName = root?.let { gameStore.rootName(it) } ?: "",
            deviceCode = Guard.deviceId(application),
            tampered = Guard.isTampered(application),
            dynamicColor = preferences.getBoolean("dynamic_color", true),
            rooted = Guard.isRooted() || Guard.isEmulator(),
            selectedCharacterId = entries.firstOrNull()?.id,
        )
        val crashed = preferences.getBoolean("last_crash", false)
        if (crashed) {
            preferences.edit().putBoolean("last_crash", false).apply()
            val trace = preferences.getString("last_crash_trace", null)
            update { it.copy(crashTrace = trace, error = "上次启动时崩溃，已跳过自动扫描") }
        }
        // 每次启动都弹一次：通过 / 未授权 / 连接失败
        update { it.copy(authDialog = true) }
        checkAuth()
    }

    private fun update(block: (UiState) -> UiState) {
        state = block(state)
    }

    /** 未授权时拦截全部功能：弹出授权对话框并返回 false。 */
    private fun requireAuth(): Boolean {
        val message = when (state.auth) {
            Allowlist.State.AUTHORIZED -> return true
            Allowlist.State.NOT_LISTED -> "本机未授权：请把设备码发给作者添加授权"
            Allowlist.State.OFFLINE -> "连接服务器失败：无法读取授权名单，请检查网络后重试"
        }
        update { it.copy(error = message, authDialog = true) }
        return false
    }

    private fun storageRoot(): File =
        getApplication<Application>().getExternalFilesDir(null) ?: getApplication<Application>().filesDir

    fun selectTab(tab: Tab) = update { it.copy(tab = tab) }

    // ---------------------------------------------------------------- importing

    fun onFolderPicked(uri: Uri) {
        if (!requireAuth()) return
        val context = getApplication<Application>()
        update { it.copy(busy = true, progress = 0f, stage = "读取模型文件夹…", error = null) }
        viewModelScope.launch {
            try {
                val target = File(storageRoot(), "imports/${System.currentTimeMillis()}")
                val result = withContext(Dispatchers.IO) {
                    Saf.importTree(context, uri, target) { progress ->
                        update { it.copy(progress = progress * 0.5f) }
                    }
                }
                update {
                    it.copy(
                        importDir = result.directory,
                        singleImport = false,
                        pmxFiles = result.pmxFiles,
                        importedBytes = result.bytes,
                        importedFiles = result.fileCount,
                        progress = 0.6f,
                    )
                }
                selectPmx(result.pmxFiles.first())
            } catch (exc: Throwable) {
                update { it.copy(busy = false, error = exc.message ?: "导入失败", stage = "") }
            }
        }
    }

    fun onSinglePmxPicked(uri: Uri) {
        if (!requireAuth()) return
        val context = getApplication<Application>()
        update { it.copy(busy = true, progress = 0.1f, stage = "读取 PMX 与同目录贴图…", error = null) }
        viewModelScope.launch {
            try {
                val dir = File(storageRoot(), "imports/single-${System.currentTimeMillis()}")
                val target = withContext(Dispatchers.IO) { Saf.importDocumentWithSiblings(context, uri, dir) }
                val pmxFiles = withContext(Dispatchers.IO) { Saf.listPmx(dir) }.ifEmpty { listOf(target) }
                update { it.copy(pmxFiles = pmxFiles, importDir = dir, singleImport = true) }
                selectPmx(target)
            } catch (exc: Throwable) {
                update { it.copy(busy = false, error = exc.message ?: "读取失败", stage = "") }
            }
        }
    }

    fun selectPmx(file: File) {
        if (!requireAuth()) return
        if (parsedPath == file.absolutePath && parsed != null) return
        update { it.copy(busy = true, progress = 0.2f, stage = "解析 PMX…", selectedPmx = file, error = null) }
        viewModelScope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) { file.readBytes() }
                val meta = withContext(Dispatchers.Default) { Pmx.readMetadata(bytes) }
                val model = withContext(Dispatchers.Default) { Pmx.load(bytes) }
                parsed = model
                parsedPath = file.absolutePath
                metadata = meta
                val height = withContext(Dispatchers.Default) { model.estimatedHeight() }
                val roles = detectRoles(model, emptyMap())
                val suggested = Naming.pinyinName(file.nameWithoutExtension)
                update {
                    it.copy(
                        busy = false,
                        progress = 0f,
                        stage = "",
                        model = ModelInfo(
                            fileName = file.name,
                            sourceName = model.name,
                            vertices = model.vertexCount,
                            triangles = model.triangleCount,
                            bones = model.bones.size,
                            materials = model.materials.size,
                            estimatedHeight = height,
                            comment = meta.comment,
                            bonePoints = model.bones.map { bone ->
                                PreviewBone(
                                    name = bone.name,
                                    parent = bone.parent,
                                    x = bone.position.x.toFloat(),
                                    y = bone.position.y.toFloat(),
                                    z = bone.position.z.toFloat(),
                                )
                            },
                        ),
                        name = it.name.ifBlank { suggested },
                        estimatedHeight = height,
                        heightText = "%.2f".format(Locale.US, height),
                        roles = roles,
                        bones = model.bones.map { it.name },
                        noticeText = meta.comment.takeIf { comment -> comment.isNotBlank() },
                        lastResult = null,
                    )
                }
            } catch (exc: Throwable) {
                parsed = null
                parsedPath = null
                update { it.copy(busy = false, stage = "", error = exc.message ?: "PMX 解析失败") }
            }
        }
    }

    private fun detectRoles(model: PmxModel, overrides: Map<String, String>): List<RoleState> =
        Rig.ALIASES.keys.map { role ->
            val automatic = runCatching { model.bones[Rig.identifyRole(model, role, emptyMap())].name }.getOrNull()
            var detected: String? = null
            var error: String? = null
            try {
                detected = model.bones[Rig.identifyRole(model, role, overrides)].name
            } catch (exc: Throwable) {
                error = exc.message
            }
            RoleState(
                role = role,
                detected = detected,
                automatic = automatic,
                error = error,
                overridden = overrides.containsKey(role),
            )
        }

    // ------------------------------------------------------------------ editing

    fun updateName(value: String) {
        if (!requireAuth()) return
        update { it.copy(name = value) }
    }

    fun regenerateName() {
        if (!requireAuth()) return
        val file = state.selectedPmx ?: return
        update { it.copy(name = Naming.pinyinName(file.nameWithoutExtension)) }
    }

    fun setAutoHeight(enabled: Boolean) {
        if (!requireAuth()) return
        update { state ->
            if (enabled) state.copy(autoHeight = true, heightText = "%.2f".format(Locale.US, state.estimatedHeight))
            else state.copy(autoHeight = false)
        }
    }

    fun updateHeight(value: String) {
        if (!requireAuth()) return
        update { it.copy(heightText = value, autoHeight = false) }
    }

    fun setAdaptThumbs(enabled: Boolean) {
        if (!requireAuth()) return
        update { it.copy(adaptThumbs = enabled) }
    }

    fun setSpecialBody(enabled: Boolean) {
        if (!requireAuth()) return
        val model = parsed ?: run {
            update { it.copy(specialBody = enabled) }
            return
        }
        update { it.copy(specialBody = enabled, busy = true, stage = "估算主体高度…", progress = 0.1f) }
        viewModelScope.launch {
            val estimate = withContext(Dispatchers.Default) {
                runCatching {
                    if (!enabled) model.estimatedHeight()
                    else SpecialBody.measure(model, Rig.identify(model, state.overridesForDetection())).heightUnits * 0.08
                }
            }
            update { current ->
                if (estimate.isSuccess) {
                    val height = estimate.getOrThrow()
                    current.copy(
                        busy = false,
                        stage = "",
                        error = null,
                        estimatedHeight = height,
                        heightText = if (current.autoHeight) "%.2f".format(Locale.US, height) else current.heightText,
                    )
                } else {
                    current.copy(busy = false, stage = "", error = estimate.exceptionOrNull()?.message)
                }
            }
        }
    }

    private fun UiState.overridesForDetection(): Map<String, String> =
        roles.filter { it.overridden && it.detected != null }.associate { it.role to it.detected!! }

    fun setOverride(role: String, bone: String) {
        if (!requireAuth()) return
        val model = parsed ?: return
        val overrides = state.overridesForDetection().toMutableMap()
        overrides[role] = bone
        update { it.copy(roles = detectRoles(model, overrides)) }
    }

    fun clearOverride(role: String) {
        if (!requireAuth()) return
        val model = parsed ?: return
        val overrides = state.overridesForDetection().toMutableMap()
        overrides.remove(role)
        update { it.copy(roles = detectRoles(model, overrides)) }
    }

    fun resetOverrides() {
        if (!requireAuth()) return
        val model = parsed ?: return
        update { it.copy(roles = detectRoles(model, emptyMap())) }
    }

    fun saveMapping(uri: Uri) {
        if (!requireAuth()) return
        val context = getApplication<Application>()
        val overrides = state.overridesForDetection()
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val json = JSONObject()
                    overrides.forEach { (role, bone) -> json.put(role, bone) }
                    context.contentResolver.openOutputStream(uri)?.use {
                        it.write(json.toString(2).toByteArray(Charsets.UTF_8))
                    } ?: throw ConversionException("无法写入映射文件")
                }
                update { it.copy(snackbar = "映射已保存") }
            } catch (exc: Throwable) {
                update { it.copy(error = exc.message) }
            }
        }
    }

    fun loadMapping(uri: Uri) {
        if (!requireAuth()) return
        val context = getApplication<Application>()
        val model = parsed ?: return
        viewModelScope.launch {
            try {
                val text = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                        ?: throw ConversionException("无法读取映射文件")
                }
                val json = JSONObject(text.trim().removePrefix("\uFEFF"))
                val overrides = HashMap<String, String>()
                json.keys().forEach { role -> overrides[role] = json.optString(role) }
                val unknown = overrides.keys - Rig.ALIASES.keys
                if (unknown.isNotEmpty()) throw ConversionException("未知关节：" + unknown.joinToString(", "))
                update { it.copy(roles = detectRoles(model, overrides), snackbar = "映射已载入") }
            } catch (exc: Throwable) {
                update { it.copy(error = exc.message) }
            }
        }
    }

    // ---------------------------------------------------------------- converting

    fun convert() {
        val gate = Guard.gate(getApplication())
        if (!gate.allowed) {
            update { it.copy(error = gate.message, authDialog = true) }
            return
        }
        if (!requireAuth()) return
        val model = parsed
        val file = state.selectedPmx
        if (model == null || file == null) {
            update { it.copy(error = "请先选择 PMX 模型") }
            return
        }
        val height = if (state.autoHeight) state.estimatedHeight else {
            state.heightText.replace(',', '.').toDoubleOrNull() ?: -1.0
        }
        if (height < 0.5 || height > 3.0) {
            update { it.copy(error = "模型总高度须在 0.5–3 米之间") }
            return
        }
        val name = state.name.trim()
        val overrides = state.overridesForDetection()
        val outputRoot = File(storageRoot(), "omsipmxtool_exports")
        var output = File(outputRoot, Naming.characterName(name))
        var index = 2
        while (output.exists()) {
            output = File(outputRoot, "${Naming.characterName(name)}_$index")
            index++
        }
        val request = ConversionRequest(
            pmxFile = file,
            textureRoot = file.parentFile ?: outputRoot,
            outputDir = output,
            name = Naming.characterName(name),
            height = height,
            overrides = overrides,
            adaptThumbs = state.adaptThumbs,
            specialBody = state.specialBody,
            heightMode = if (state.autoHeight) {
                if (state.specialBody) "mmd_body_bounds_0.08" else "mmd_bounds_0.08"
            } else "manual",
        )
        update {
            it.copy(
                busy = true,
                progress = 0f,
                stage = "开始转换…",
                error = null,
                lastResult = null,
                tab = Tab.CONVERT,
            )
        }
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.Default) {
                    Exporter().convert(request, model) { stage, progress ->
                        update { current -> current.copy(stage = stage, progress = progress) }
                    }
                }
                val entry = library.entryFrom(result)
                val entries = (listOf(entry) + library.load()).sortedByDescending { it.createdAt }
                library.save(entries)
                update {
                    it.copy(
                        busy = false,
                        progress = 1f,
                        stage = "完成",
                        lastResult = result,
                        library = entries,
                        snackbar = "人物包已生成：${result.character}",
                    )
                }
            } catch (exc: Throwable) {
                val raw = exc.message ?: "转换失败"
                val hint = if (state.singleImport && raw.startsWith("Missing texture:")) {
                    "$raw（单文件模式未能带入同目录贴图，请改用「选择模型文件夹」选整个模型文件夹）"
                } else raw
                update { it.copy(busy = false, stage = "", error = hint) }
            }
        }
    }

    // ------------------------------------------------------------------ library

    fun deleteEntry(entry: LibraryEntry) {
        if (!requireAuth()) return
        viewModelScope.launch {
            update { it.copy(snackbar = "正在删除「${entry.character}」…") }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    var restored = 0
                    val notes = mutableListOf<String>()
                    val root = state.gameUri
                    if (root != null) {
                        runCatching { gameStore.uninstall(root, entry.id) }
                            .onSuccess { restored = it }
                            .onFailure { notes += "游戏目录未清理：${it.message}" }
                    } else {
                        notes += "尚未选择游戏目录，未清理游戏内文件"
                    }
                    val dir = File(entry.packageDir)
                    if (dir.exists() && !dir.deleteRecursively()) notes += "本地人物包删除失败"
                    val entries = library.load().filterNot { it.id == entry.id }
                    library.save(entries)
                    Triple(entries, restored, notes)
                }
            }
            result.onSuccess { (entries, restored, notes) ->
                val snack = buildString {
                    append("已删除“${entry.character}”")
                    if (restored > 0) append("，恢复 $restored 张地图的司机列表")
                    if (notes.isNotEmpty()) append("；").append(notes.joinToString("；"))
                }
                update { it.copy(library = entries.sortedByDescending { item -> item.createdAt }, snackbar = snack) }
            }.onFailure { error ->
                update { it.copy(error = "删除失败：${error.message ?: "未知错误"}") }
            }
        }
    }

    fun shareEntry(context: Context, entry: LibraryEntry) {
        if (!requireAuth()) return
        viewModelScope.launch {
            try {
                val directory = File(entry.packageDir)
                if (!directory.isDirectory) throw ConversionException("人物包目录已不存在")
                val zip = File(storageRoot(), "share/${entry.character}.zip")
                withContext(Dispatchers.IO) { Saf.zip(directory, zip) }
                Saf.shareFile(context, zip, "application/zip")
            } catch (exc: Throwable) {
                update { it.copy(error = exc.message) }
            }
        }
    }

    /** 导出到公共下载目录，供 MT 管理器直接浏览/解压。 */
    fun exportForMt(id: String) {
        if (!requireAuth()) return
        val entry = state.library.firstOrNull { it.id == id }
        if (entry == null) {
            update { it.copy(error = "角色库中没有这个角色") }
            return
        }
        update { it.copy(snackbar = "正在导出给 MT 管理器…") }
        viewModelScope.launch {
            try {
                val path = withContext(Dispatchers.IO) {
                    val directory = File(entry.packageDir)
                    if (!directory.isDirectory) throw ConversionException("人物包目录已不存在，请重新转换")
                    val zip = File(storageRoot(), "share/${entry.character}-MT.zip")
                    Saf.zip(directory, zip, MtGuide.files(entry))
                    val saved = PublicExport.saveToDownloads(getApplication(), zip)
                    zip.delete()
                    saved
                }
                update { it.copy(snackbar = "已导出：$path") }
            } catch (exc: Throwable) {
                update { it.copy(error = exc.message ?: "导出失败") }
            }
        }
    }

    fun dismissCrash() = update { it.copy(crashTrace = null) }

    fun consumeSnackbar() = update { it.copy(snackbar = null) }

    fun dismissError() = update { it.copy(error = null) }

    fun acknowledgeNotice() = update { it.copy(noticeText = null) }

    fun acknowledgeStartupNotice() {
        preferences.edit().putBoolean("startup_notice_v1", true).apply()
        update { it.copy(startupNotice = false) }
    }

    // -------------------------------------------------------------------- game

    fun pickGameRoot(uri: Uri) {
        if (!requireAuth()) return
        runCatching { gameStore.rememberRoot(uri) }
            .onFailure { update { state -> state.copy(error = "无法保存目录授权：${it.message}") } }
        update {
            it.copy(
                gameUri = uri,
                gameRootName = gameStore.rootName(uri),
                gameMaps = emptyList(),
                selectedMaps = emptySet(),
                gameMessage = null,
                error = null,
            )
        }
        rescanGame()
    }

    fun rescanGame() {
        if (!requireAuth()) return
        val uri = state.gameUri ?: return
        update { it.copy(gameBusy = true, gameMessage = null) }
        viewModelScope.launch {
            try {
                val scan = withContext(Dispatchers.IO) { gameStore.scan(uri) }
                update { current ->
                    current.copy(
                        gameBusy = false,
                        gameRootName = scan.rootName,
                        gameMaps = scan.maps,
                        selectedMaps = scan.maps.map { map -> map.name }.toSet(),
                        gameMessage = "找到 ${scan.maps.size} 张地图 · Humans 下有 ${scan.humans} 个角色目录",
                    )
                }
            } catch (exc: Throwable) {
                update { it.copy(gameBusy = false, error = exc.message ?: "扫描失败") }
            }
        }
    }

    fun toggleMap(name: String) {
        if (!requireAuth()) return
        update { current ->
            current.copy(
                selectedMaps = if (name in current.selectedMaps) current.selectedMaps - name
                else current.selectedMaps + name,
            )
        }
    }

    fun selectAllMaps(all: Boolean) {
        if (!requireAuth()) return
        update { current ->
            current.copy(selectedMaps = if (all) current.gameMaps.map { it.name }.toSet() else emptySet())
        }
    }

    fun selectCharacter(id: String) {
        if (!requireAuth()) return
        update { it.copy(selectedCharacterId = id) }
    }

    fun applyToGame() {
        if (!requireAuth()) return
        val uri = state.gameUri
        if (uri == null) {
            update { it.copy(error = "请先选择 OMSI 内容目录（含 maps 与 Humans）") }
            return
        }
        val entry = state.library.firstOrNull { it.id == state.selectedCharacterId }
        if (entry == null) {
            update { it.copy(error = "请先在角色库中选择一个角色") }
            return
        }
        val maps = state.selectedMaps.toList()
        if (maps.isEmpty()) {
            update { it.copy(error = "请至少选择一张地图") }
            return
        }
        val packageDir = File(entry.packageDir)
        update { it.copy(gameBusy = true, gameMessage = "正在安装到 Humans…", error = null) }
        viewModelScope.launch {
            try {
                val outcome = withContext(Dispatchers.IO) {
                    val relative = gameStore.install(uri, packageDir, entry.id)
                    val failed = ArrayList<String>()
                    maps.forEach { map ->
                        runCatching { gameStore.activate(uri, map, relative) }
                            .onFailure { failed.add("$map：${it.message}") }
                    }
                    relative to failed
                }
                val scan = withContext(Dispatchers.IO) { runCatching { gameStore.scan(uri) }.getOrNull() }
                val (relative, failed) = outcome
                val message = buildString {
                    append("已安装 $relative；成功应用 ${maps.size - failed.size} 张地图")
                    if (failed.isNotEmpty()) {
                        append("，失败 ${failed.size} 张：")
                        append(failed.joinToString("；"))
                    }
                }
                update {
                    it.copy(
                        gameBusy = false,
                        gameMessage = message,
                        gameMaps = scan?.maps ?: it.gameMaps,
                    )
                }
            } catch (exc: Throwable) {
                update { it.copy(gameBusy = false, error = exc.message ?: "应用到游戏失败") }
            }
        }
    }

    fun restoreGame() {
        if (!requireAuth()) return
        val uri = state.gameUri ?: return
        val maps = state.selectedMaps.toList()
        if (maps.isEmpty()) {
            update { it.copy(error = "请至少选择一张地图") }
            return
        }
        update { it.copy(gameBusy = true, gameMessage = "正在恢复原司机…", error = null) }
        viewModelScope.launch {
            try {
                val outcome = withContext(Dispatchers.IO) {
                    var done = 0
                    val failed = ArrayList<String>()
                    maps.forEach { map ->
                        runCatching { gameStore.restore(uri, map) }
                            .onSuccess { done++ }
                            .onFailure { failed.add("$map：${it.message}") }
                    }
                    done to failed
                }
                val scan = withContext(Dispatchers.IO) { runCatching { gameStore.scan(uri) }.getOrNull() }
                val (done, failed) = outcome
                update {
                    it.copy(
                        gameBusy = false,
                        gameMessage = buildString {
                            append("已恢复 $done 张地图")
                            if (failed.isNotEmpty()) append("；跳过 ${failed.size} 张：${failed.joinToString("；")}")
                        },
                        gameMaps = scan?.maps ?: it.gameMaps,
                    )
                }
            } catch (exc: Throwable) {
                update { it.copy(gameBusy = false, error = exc.message ?: "恢复失败") }
            }
        }
    }

    // -------------------------------------------------------------- authorise

    fun setDynamicColor(enabled: Boolean) {
        preferences.edit().putBoolean("dynamic_color", enabled).apply()
        update { it.copy(dynamicColor = enabled) }
    }

    fun openAuthDialog(open: Boolean) = update { it.copy(authDialog = open) }

    fun checkAuth() {
        val device = state.deviceCode
        if (device.isBlank()) {
            update { it.copy(auth = Allowlist.State.OFFLINE, authDetail = "无法读取本机标识", authChecked = true) }
            return
        }
        update { it.copy(authBusy = true) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { Allowlist.check(device) }
            update {
                it.copy(
                    authBusy = false,
                    auth = result.state,
                    authChecked = true,
                    authDetail = when (result.state) {
                        Allowlist.State.AUTHORIZED -> "授权已确认"
                        Allowlist.State.NOT_LISTED -> "名单里没有本机标识"
                        Allowlist.State.OFFLINE -> result.detail.ifBlank { "网络不可用" }
                    },
                )
            }
            if (result.state == Allowlist.State.AUTHORIZED && state.gameUri != null) {
                rescanGame()
            }
        }
    }
}