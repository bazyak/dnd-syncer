package com.bazyak.dndsyncer.phone

/** Выбор активного сервиса, а не версии SDK: перенос Modes включается флагом ОС. */
internal object ZenDumpSource {

    fun read(exec: (String) -> String?): String? {
        for (service in listOf("contextual_mode", "notification")) {
            val dump = exec("dumpsys $service") ?: continue
            currentConfig(dump)?.let { return it }
        }
        return null
    }

    /**
     * После mConfig идут логи со СТАРЫМИ ZenRule. Их порядок не определяет
     * текущее состояние: читаем только конфигурацию текущего пользователя.
     */
    fun currentConfig(dump: String): String? {
        val start = Regex("(?m)^([ \\t]*)mConfig=ZenModeConfig\\[").find(dump) ?: return null
        val indent = start.groupValues[1]
        val end = dump.indexOf("\n${indent}mSuppressedEffects=", start.range.last + 1)
        if (end < 0) return null
        val config = dump.substring(start.range.first, end)
        // Пустой/неподдерживаемый дамп — ошибка чтения, а не «всё выключено».
        return config.takeIf { it.contains("manualRule=") }
    }
}
