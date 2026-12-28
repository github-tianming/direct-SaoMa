package com.saoma.quickwheel.data.db

import com.saoma.quickwheel.data.model.LaunchSpec
import com.saoma.quickwheel.data.model.ShortcutRef
import com.saoma.quickwheel.data.model.Verification
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** Room 列里以 JSON 文本存放的复合字段编解码（LaunchSpec / fallbacks / shortcutRef / verification）。 */
object DataCodec {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        classDiscriminator = "type"
    }

    private val launchSerializer = LaunchSpec.serializer()
    private val launchListSerializer = ListSerializer(launchSerializer)

    fun encodeLaunch(spec: LaunchSpec?): String? =
        spec?.let { json.encodeToString(launchSerializer, it) }

    fun decodeLaunch(text: String?): LaunchSpec? =
        text?.takeIf { it.isNotBlank() }?.let { raw ->
            runCatching { json.decodeFromString(launchSerializer, raw) }.getOrNull()
        }

    fun encodeLaunchList(specs: List<LaunchSpec>): String? =
        if (specs.isEmpty()) null else json.encodeToString(launchListSerializer, specs)

    fun decodeLaunchList(text: String?): List<LaunchSpec> =
        text?.takeIf { it.isNotBlank() }?.let { raw ->
            runCatching { json.decodeFromString(launchListSerializer, raw) }.getOrNull()
        } ?: emptyList()

    fun encodeShortcutRef(ref: ShortcutRef?): String? =
        ref?.let { runCatching { json.encodeToString(ShortcutRef.serializer(), it) }.getOrNull() }

    fun decodeShortcutRef(text: String?): ShortcutRef? =
        text?.takeIf { it.isNotBlank() }?.let { raw ->
            runCatching { json.decodeFromString(ShortcutRef.serializer(), raw) }.getOrNull()
        }

    fun encodeVerification(v: Verification?): String? =
        v?.let { runCatching { json.encodeToString(Verification.serializer(), it) }.getOrNull() }

    fun decodeVerification(text: String?): Verification? =
        text?.takeIf { it.isNotBlank() }?.let { raw ->
            runCatching { json.decodeFromString(Verification.serializer(), raw) }.getOrNull()
        }
}
