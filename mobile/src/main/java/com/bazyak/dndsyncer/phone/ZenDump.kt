package com.bazyak.dndsyncer.phone

import android.content.Context
import com.bazyak.dndsyncer.core.FileLog
import com.bazyak.dndsyncer.core.Shell

/**
 * Разбор текущей Zen-конфигурации из contextual_mode или notification.
 *
 * Нужен потому, что zen_mode на телефоне — общий флаг: ночной режим и
 * "Не беспокоить" поднимают его одинаково, а различить их можно только по
 * правилам.
 *
 * Дамп содержит также историю. ZenDumpSource оставляет только mConfig,
 * иначе старое правило из истории могло бы затереть актуальное состояние.
 */
object ZenDump {

    data class Rule(
        val id: String,
        val conditionId: String,
        val name: String,
        val pkg: String,
        val type: String,
        val active: Boolean,
    ) {
        val isBedtime: Boolean get() = type == BEDTIME_TYPE
        val isManual: Boolean get() = id == SyncFilter.MANUAL

        /** Активные правила бывают и безобидными: "Игровая панель" ничего не глушит. */
        val silences: Boolean get() = zenMode != "ZEN_MODE_OFF"

        internal var zenMode: String = ""
    }

    data class State(
        val dnd: Boolean,
        val night: Boolean,
        val bedtimeRuleId: String?,
        val bedtimeConditionId: String?,
        /** Активные правила, которые выбраны для синхронизации. */
        val activeDndRules: List<Rule> = emptyList(),
        /** Всё, что есть в системе — для экрана выбора. */
        val allRules: List<Rule> = emptyList(),
        /** Осколок implicit_<пакет> от ранних сборок, если он ещё висит. */
        val implicitRuleId: String? = null,
    )

    private val ID = Regex("""^(?:manualRule=)?ZenRule\[id=([^,]+),state=(STATE_\w+)""")
    private val OVERRIDE = Regex("""conditionOverride=(OVERRIDE_\w+)""")
    private val TYPE = Regex(""",type=(-?\d+)""")
    private val ZEN_MODE = Regex("""zenMode=(ZEN_MODE_\w+)""")
    private val CONDITION_ID = Regex("""conditionId=([^,]*)""")
    private val NAME = Regex("""name=([^,]*)""")
    private val PKG = Regex("""pkg=([^,]*)""")

    fun read(context: Context, verbose: Boolean = false): State? {
        val state = ZenDumpSource.read(Shell::exec)?.let { config ->
            parse(config, context.packageName) { SyncFilter.isEnabled(context, it) }
        } ?: run {
            FileLog.w(TAG, "текущая Zen-конфигурация недоступна или формат не поддерживается")
            return null
        }

        if (verbose) {
            val trace = state.allRules.filter { it.active }.joinToString("\n") {
                "активно: ${it.name} [${it.id}] type=${it.type} ${it.zenMode}"
            }
            FileLog.block(TAG, "активные правила", trace.ifBlank { "нет" })
        }
        FileLog.d(
            TAG,
            "дамп → dnd=${state.dnd} (${state.activeDndRules.joinToString { it.name }}) " +
                "night=${state.night}",
        )
        return state
    }

    internal fun parse(config: String, packageName: String, isEnabled: (Rule) -> Boolean): State? {
        // Только правила текущей конфигурации, без истории и других пользователей.
        val rules = LinkedHashMap<String, Rule>()
        var implicit: String? = null
        var sawManual = false

        for (raw in config.lineSequence()) {
            val line = raw.trimStart()
            if (line.startsWith("deletedRules=")) break
            val manual = line.startsWith("manualRule=")
            if (manual) {
                sawManual = true
                if (line.startsWith("manualRule=null")) continue
            } else if (!line.startsWith("ZenRule[")) continue
            // Если формат правила изменился, не публикуем ложное выключение.
            val match = ID.find(line) ?: return null
            // Android 16 может печатать id=null у ручного правила.
            val id = if (manual) SyncFilter.MANUAL else match.groupValues[1]

            // С Android 15 ручное включение автоправила не меняет state,
            // а ставит поверх него conditionOverride: "Вождение" висело как
            // STATE_FALSE + OVERRIDE_ACTIVATE, будучи при этом включённым.
            val override = OVERRIDE.find(line)?.groupValues?.get(1)
            val active = !line.contains(",enabled=FALSE,") && when (override) {
                "OVERRIDE_ACTIVATE" -> true
                "OVERRIDE_DEACTIVATE" -> false
                else -> match.groupValues[2] == "STATE_TRUE"
            }

            if (id.startsWith("implicit_")) {
                if (id == "implicit_$packageName") implicit = id
                continue
            }

            val rule = Rule(
                id = id,
                conditionId = CONDITION_ID.find(line)?.groupValues?.get(1).orEmpty(),
                name = NAME.find(line)?.groupValues?.get(1)?.takeIf { it != "null" }
                    ?: if (id == SyncFilter.MANUAL) "Не беспокоить" else id,
                pkg = PKG.find(line)?.groupValues?.get(1).orEmpty(),
                type = TYPE.find(line)?.groupValues?.get(1).orEmpty(),
                active = active,
            ).apply { zenMode = ZEN_MODE.find(line)?.groupValues?.get(1) ?: return null }

            rules[id] = rule
        }
        if (!sawManual) return null

        val all = rules.values.toList()
        val bedtime = all.firstOrNull { it.isBedtime }

        // Учитываем только выбранные для синхронизации режимы: на часах
        // фильтров нет, и "Вождение" там заглушило бы вообще всё.
        val activeDnd = all.filter {
            it.active && it.silences && !it.isBedtime && isEnabled(it)
        }
        val night = bedtime?.active == true && isEnabled(bedtime)

        return State(
            dnd = activeDnd.isNotEmpty(),
            night = night,
            bedtimeRuleId = bedtime?.id,
            bedtimeConditionId = bedtime?.conditionId,
            activeDndRules = activeDnd,
            allRules = all,
            implicitRuleId = implicit,
        )
    }

    private const val TAG = "ZenDump"
    private const val BEDTIME_TYPE = "3"
}
