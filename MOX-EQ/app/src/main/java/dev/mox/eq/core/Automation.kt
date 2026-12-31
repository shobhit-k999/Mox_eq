package dev.mox.eq.core

import androidx.compose.runtime.mutableStateListOf
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.UUID

object Trigger {
    const val MANUAL = 0; const val WIRED_ON = 1; const val WIRED_OFF = 2; const val BT_ON = 3; const val BT_OFF = 4
    const val PROFILE = 5; const val TIME = 6; const val CHARGE_ON = 7; const val CHARGE_OFF = 8
    val labels = listOf("Manual only", "Wired output connected", "Wired output disconnected", "Bluetooth connected", "Bluetooth disconnected",
        "Device profile selected", "Time of day", "Charger connected", "Charger disconnected")
}

object ActionType {
    const val PRESET = 0; const val PROFILE = 1; const val POWER = 2; const val EFFECT = 3
    val labels = listOf("Activate preset", "Switch device profile", "Processing on/off", "Set effect")
}

class RuleAction(val type: Int, val arg: String, val value: Float)
class Rule(val id: String, val name: String, val enabled: Boolean, val trigger: Int, val arg: String, val actions: List<RuleAction>) {
    fun copy(name: String = this.name, enabled: Boolean = this.enabled, trigger: Int = this.trigger, arg: String = this.arg, actions: List<RuleAction> = this.actions) =
        Rule(id, name, enabled, trigger, arg, actions)
}
class RunEntry(val time: Long, val rule: String, val cause: String, val result: String, val ok: Boolean)

/**
 * Rules run only while the MOX-EQ process is alive (app open, or the background service running while processing is on).
 * The list order is the priority: rules lower in the list run first, so the top rule has the final say on conflicts.
 */
object Automation {
    val rules = mutableStateListOf<Rule>()
    val history = mutableStateListOf<RunEntry>()
    private var depth = 0
    private var lastMinute = -1

    fun init() { rules.clear(); history.clear(); Store.readJson("rules.json")?.let { fromJson(it, true) } }

    fun toJson(withHistory: Boolean = true): JSONObject = JSONObject().put("version", 1).put("rules", JSONArray().also { a ->
        rules.forEach { r -> a.put(JSONObject().put("id", r.id).put("name", r.name).put("enabled", r.enabled).put("trigger", r.trigger).put("arg", r.arg)
            .put("actions", JSONArray().also { x -> r.actions.forEach { x.put(JSONObject().put("type", it.type).put("arg", it.arg).put("value", it.value.toDouble())) } })) }
    }).apply { if (withHistory) put("history", JSONArray().also { a -> history.forEach {
        a.put(JSONObject().put("t", it.time).put("r", it.rule).put("c", it.cause).put("m", it.result).put("ok", it.ok)) } }) }

    fun fromJson(o: JSONObject, withHistory: Boolean) {
        val a = o.optJSONArray("rules") ?: return
        val out = ArrayList<Rule>()
        for (i in 0 until minOf(a.length(), 100)) {
            val r = a.optJSONObject(i) ?: continue
            val name = PresetCodec.cleanName(r.optString("name")); val t = r.optInt("trigger", -1)
            if (name.isEmpty() || t !in Trigger.labels.indices) continue
            val acts = ArrayList<RuleAction>()
            r.optJSONArray("actions")?.let { x -> for (k in 0 until minOf(x.length(), 8)) x.optJSONObject(k)?.let { j ->
                val ty = j.optInt("type", -1); val v = j.optDouble("value", 0.0).toFloat()
                if (ty in ActionType.labels.indices && !v.isNaN() && (ty != ActionType.EFFECT || Fx.map.containsKey(j.optString("arg"))))
                    acts.add(RuleAction(ty, j.optString("arg").take(80), v)) } }
            out.add(Rule(r.optString("id").ifEmpty { UUID.randomUUID().toString() }, name, r.optBoolean("enabled", true), t, r.optString("arg").take(80), acts))
        }
        rules.clear(); rules.addAll(out.distinctBy { it.id })
        if (withHistory) o.optJSONArray("history")?.let { h -> for (i in 0 until minOf(h.length(), 100)) h.optJSONObject(i)?.let {
            history.add(RunEntry(it.optLong("t"), it.optString("r").take(64), it.optString("c").take(80), it.optString("m").take(200), it.optBoolean("ok", true))) } }
    }
    fun save() { Store.write("rules.json", toJson().toString()) }

    fun put(r: Rule) { val i = rules.indexOfFirst { it.id == r.id }; if (i >= 0) rules[i] = r else rules.add(r); save() }
    fun create(name: String) = Rule(UUID.randomUUID().toString(), name, true, Trigger.MANUAL, "", emptyList())
    fun delete(id: String) { rules.removeAll { it.id == id }; save() }
    fun move(id: String, up: Boolean) {
        val i = rules.indexOfFirst { it.id == id }; val j = if (up) i - 1 else i + 1
        if (i < 0 || j !in rules.indices) return
        val r = rules.removeAt(i); rules.add(j, r); save()
    }
    fun clearHistory() { history.clear(); save() }

    fun describe(r: Rule): String = Trigger.labels[r.trigger] + when (r.trigger) {
        Trigger.BT_ON, Trigger.BT_OFF -> if (r.arg.isBlank()) " (any device)" else ": ${r.arg}"
        Trigger.PROFILE -> ": " + (Profiles.list.firstOrNull { it.id == r.arg }?.name ?: "missing profile")
        Trigger.TIME -> ": " + timeText(r.arg)
        else -> ""
    }
    fun describe(a: RuleAction): String = when (a.type) {
        ActionType.PRESET -> "Preset: " + (PresetStore.find(a.arg)?.name ?: "missing preset")
        ActionType.PROFILE -> "Profile: " + (Profiles.list.firstOrNull { it.id == a.arg }?.name ?: "missing profile")
        ActionType.POWER -> if (a.value > 0f) "Processing on" else "Processing off"
        else -> (Fx.map[a.arg]?.let { d -> d.label + if (d.toggle) (if (a.value > 0f) " on" else " off") else " = ${a.value.fmt()} ${d.unit}" } ?: "missing effect")
    }

    /** arg format for time rules: "HH:mm|days" where days are digits 1 (Sunday) to 7 (Saturday); no days = every day. */
    fun timeText(arg: String): String {
        val t = arg.substringBefore("|"); val d = arg.substringAfter("|", "")
        val names = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
        return t + if (d.isBlank() || d.length >= 7) " every day" else " " + d.mapNotNull { names.getOrNull(it - '1') }.joinToString(" ")
    }

    private fun matches(r: Rule, trigger: Int, detail: String): Boolean = r.enabled && r.trigger == trigger && when (trigger) {
        Trigger.BT_ON, Trigger.BT_OFF -> r.arg.isBlank() || detail.contains(r.arg, true)
        Trigger.PROFILE -> r.arg == detail
        Trigger.TIME -> r.arg == detail
        else -> true
    }

    /** Called by the app for real events. Returns the number of rules that ran. */
    fun fire(trigger: Int, detail: String = ""): Int {
        if (depth > 2) return 0
        val hit = rules.filter { matches(it, trigger, detail) }.reversed()
        hit.forEach { run(it, Trigger.labels[trigger] + if (detail.isNotBlank() && trigger != Trigger.PROFILE && trigger != Trigger.TIME) " ($detail)" else "") }
        return hit.size
    }

    /** Called once a minute while the process is alive. */
    fun tick() {
        val c = Calendar.getInstance()
        val m = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
        if (m == lastMinute) return
        lastMinute = m
        val hhmm = "%02d:%02d".format(m / 60, m % 60); val day = ('0' + c.get(Calendar.DAY_OF_WEEK))
        rules.filter { it.enabled && it.trigger == Trigger.TIME && it.arg.substringBefore("|") == hhmm &&
            (it.arg.substringAfter("|", "").let { d -> d.isBlank() || day in d }) }.reversed().forEach { run(it, "Time $hhmm") }
    }

    fun run(r: Rule, cause: String = "Manual run") {
        depth++
        val msgs = ArrayList<String>(); var ok = true
        try {
            if (r.actions.isEmpty()) { msgs.add("no actions"); ok = false }
            for (a in r.actions) when (a.type) {
                ActionType.PRESET -> PresetStore.find(a.arg)?.let { AudioState.applyPreset(it, "Automation"); msgs.add("preset ${it.name}") } ?: run { msgs.add("preset missing"); ok = false }
                ActionType.PROFILE -> Profiles.list.firstOrNull { it.id == a.arg }?.let { Profiles.select(it.id, true); msgs.add("profile ${it.name}") } ?: run { msgs.add("profile missing"); ok = false }
                ActionType.POWER -> { AudioState.setPower(a.value > 0f); msgs.add(if (a.value > 0f) "processing on" else "processing off") }
                ActionType.EFFECT -> if (Fx.map.containsKey(a.arg)) { AudioState.setFx(a.arg, a.value); msgs.add(describe(a)) } else { msgs.add("effect missing"); ok = false }
            }
        } catch (e: Exception) { msgs.add("error: ${e.message}"); ok = false }
        depth--
        history.add(0, RunEntry(System.currentTimeMillis(), r.name, cause, msgs.joinToString(", "), ok))
        while (history.size > 100) history.removeAt(history.lastIndex)
        save()
        AppLog.add(if (ok) 0 else 1, "Rule \"${r.name}\" ($cause): ${msgs.joinToString(", ")}", "AUTO")
    }
}
