package com.saoma.quickwheel.data.model

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** 宏步骤的 JSON 编解码（落 Room 的 stepsJson 列）。 */
object MacroCodec {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        classDiscriminator = "type"
    }

    private val listSerializer = ListSerializer(MacroStep.serializer())

    fun encodeSteps(steps: List<MacroStep>): String = json.encodeToString(listSerializer, steps)

    /** 空字符串返回空列表；非法 JSON / 未知步骤类型抛出异常，由调用方决定降级策略。 */
    fun decodeSteps(text: String?): List<MacroStep> {
        if (text.isNullOrBlank()) return emptyList()
        return json.decodeFromString(listSerializer, text)
    }
}
