package com.saoma.quickwheel.data.catalog

import android.content.Context
import com.saoma.quickwheel.data.model.Entry
import com.saoma.quickwheel.data.model.EntryKind
import com.saoma.quickwheel.data.model.EntryStatus
import com.saoma.quickwheel.data.model.LaunchSpec
import com.saoma.quickwheel.data.model.ShortcutRef
import com.saoma.quickwheel.data.model.Verification
import com.saoma.quickwheel.data.model.WheelSide
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** 解析后的内置目录。 */
data class Catalog(
    val schemaVersion: Int,
    val updatedAt: String?,
    val entries: List<Entry>,
)

/** assets/catalog.json 的反序列化模型（字段与真机验证版一致，未知字段忽略）。 */
@Serializable
data class CatalogDto(
    val schemaVersion: Int = 1,
    val updatedAt: String? = null,
    val verifiedOn: VerifiedOnDto? = null,
    val notes: List<String> = emptyList(),
    val entries: List<CatalogEntryDto> = emptyList(),
)

@Serializable
data class VerifiedOnDto(
    val device: String? = null,
    val os: String? = null,
    val apps: Map<String, String> = emptyMap(),
)

@Serializable
data class CatalogEntryDto(
    val id: String,
    val wheel: String,
    val appName: String = "",
    val packageName: String? = null,
    val label: String,
    val icon: String? = null,
    val status: String = "unknown",
    val marker: String? = null,
    val fallback: String? = null,
    val launch: LaunchDto? = null,
    val fallbacks: List<LaunchDto> = emptyList(),
    val shortcutRef: ShortcutRef? = null,
    val verification: Verification? = null,
)

@Serializable
sealed interface LaunchDto {
    fun toModel(defaultPackage: String?): LaunchSpec

    @Serializable
    @SerialName("INTENT")
    data class IntentDto(
        val action: String? = null,
        val component: String? = null,
        val extras: Map<String, String> = emptyMap(),
        val flags: List<String> = emptyList(),
    ) : LaunchDto {
        override fun toModel(defaultPackage: String?): LaunchSpec =
            LaunchSpec.Intent(action = action, component = component, extras = extras, flags = flags)
    }

    @Serializable
    @SerialName("DEEPLINK")
    data class DeepLinkDto(
        val uri: String,
        val packageName: String? = null,
        val component: String? = null,
    ) : LaunchDto {
        override fun toModel(defaultPackage: String?): LaunchSpec =
            LaunchSpec.DeepLink(uri = uri, packageName = packageName, component = component)
    }

    @Serializable
    @SerialName("SHORTCUT")
    data class ShortcutDto(
        val packageName: String? = null,
        val shortcutId: String,
    ) : LaunchDto {
        override fun toModel(defaultPackage: String?): LaunchSpec =
            LaunchSpec.Shortcut(packageName = packageName ?: defaultPackage, shortcutId = shortcutId)
    }

    @Serializable
    @SerialName("MACRO")
    data class MacroDto(val macroId: String) : LaunchDto {
        override fun toModel(defaultPackage: String?): LaunchSpec = LaunchSpec.MacroRef(macroId)
    }
}

object CatalogLoader {

    private val json = Json {
        ignoreUnknownKeys = true
        classDiscriminator = "type"
    }

    /** 解析目录文本；entries 的 sortOrder 按数组下标赋值，createdAt / updatedAt 取 now。 */
    fun parseCatalog(text: String, now: Long = 0L): Catalog {
        val dto = json.decodeFromString(CatalogDto.serializer(), text)
        val entries = dto.entries.mapIndexed { index, item -> item.toEntry(index, now) }
        return Catalog(
            schemaVersion = dto.schemaVersion,
            updatedAt = dto.updatedAt,
            entries = entries,
        )
    }

    suspend fun loadFromAssets(
        context: Context,
        assetName: String = "catalog.json",
        now: Long = System.currentTimeMillis(),
    ): Catalog {
        val text = withContext(Dispatchers.IO) {
            context.assets.open(assetName).bufferedReader().use { it.readText() }
        }
        return parseCatalog(text, now)
    }
}

internal fun CatalogEntryDto.toEntry(index: Int, now: Long): Entry {
    val wheelSide = when (wheel.uppercase()) {
        "LEFT" -> WheelSide.LEFT
        "RIGHT" -> WheelSide.RIGHT
        else -> WheelSide.PENDING
    }
    return Entry(
        id = id,
        wheel = wheelSide,
        kind = EntryKind.BUILTIN,
        label = label,
        appName = appName,
        packageName = packageName,
        icon = icon,
        status = EntryStatus.fromStorage(status),
        marker = marker,
        fallback = fallback,
        launch = launch?.toModel(packageName),
        fallbacks = fallbacks.map { it.toModel(packageName) },
        shortcutRef = shortcutRef,
        verification = verification,
        enabled = true,
        sortOrder = index,
        createdAt = now,
        updatedAt = now,
    )
}
