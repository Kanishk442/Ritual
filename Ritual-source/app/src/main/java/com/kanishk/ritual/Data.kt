package com.kanishk.ritual

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.core.content.ContextCompat
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.time.LocalDate

data class Step(val id: String, val text: String)
data class Routine(val id: String, val name: String, val emoji: String, val steps: List<Step>)
data class TaskItem(val id: String, val title: String, val due: Long?, val done: Boolean = false, val notes: String = "", val doneAt: Long = 0)
data class AlarmItem(val id: String, val hour: Int, val minute: Int, val days: Int = 127, val enabled: Boolean = true, val puzzle: Boolean = true)
data class Rem(val id: String, val title: String, val hour: Int, val minute: Int, val kind: String)
data class PlaceItem(val id: String, val name: String, val lat: Double, val lon: Double, val radius: Float, val enterAction: String, val exitAction: String, val enterMsg: String, val exitMsg: String)
data class Rule(val id: String, val trigger: String, val arg: String, val action: String, val param: String, val from: String = "", val to: String = "", val enabled: Boolean = true)
data class ClassItem(val id: String, val day: Int, val sh: Int, val sm: Int, val eh: Int, val em: Int, val name: String)
data class Notif(val pkg: String, val app: String, val title: String, val text: String, val time: Long, val cat: String = "", val key: String = "")
data class Birthday(val id: String, val name: String, val phone: String, val month: Int, val day: Int, val msg: String = "")
data class Bill(val id: String, val name: String, val amount: String, val day: Int, val lead: Int = 2)

object Store {
    lateinit var sp: SharedPreferences
    val gson = Gson()
    fun init(c: Context) { if (!::sp.isInitialized) sp = c.applicationContext.getSharedPreferences("ritual", 0) }
    inline fun <reified T> list(key: String): MutableList<T> = try {
        gson.fromJson<List<T>>(sp.getString(key, "[]"), TypeToken.getParameterized(List::class.java, T::class.java).type).toMutableList()
    } catch (e: Exception) { mutableListOf() }
    fun put(key: String, v: Any) { sp.edit().putString(key, gson.toJson(v)).apply() }
}

object DB {
    private var ready = false
    val routines = mutableStateListOf<Routine>()
    val tasks = mutableStateListOf<TaskItem>()
    val alarms = mutableStateListOf<AlarmItem>()
    val rems = mutableStateListOf<Rem>()
    val places = mutableStateListOf<PlaceItem>()
    val marks = mutableStateListOf<String>()
    val birthdays = mutableStateListOf<Birthday>()
    val bills = mutableStateListOf<Bill>()
    val rules = mutableStateListOf<Rule>()
    val shop = mutableStateListOf<ShopItem>()
    val classes = mutableStateListOf<ClassItem>()
    private var appCtx: Context? = null
    val cfg = mutableStateMapOf<String, String>()

    @Synchronized
    fun load(c: Context) {
        if (ready) return
        Store.init(c)
        val first = !Store.sp.contains("routines")
        routines.addAll(Store.list<Routine>("routines"))
        tasks.addAll(Store.list<TaskItem>("tasks"))
        alarms.addAll(Store.list<AlarmItem>("alarms"))
        rems.addAll(Store.list<Rem>("rems"))
        places.addAll(Store.list<PlaceItem>("places"))
        marks.addAll(Store.list<String>("marks"))
        birthdays.addAll(Store.list<Birthday>("birthdays"))
        bills.addAll(Store.list<Bill>("bills"))
        rules.addAll(Store.list<Rule>("rules"))
        shop.addAll(Store.list<ShopItem>("shop"))
        classes.addAll(Store.list<ClassItem>("classes"))
        appCtx = c.applicationContext
        try {
            cfg.putAll(Store.gson.fromJson<Map<String, String>>(Store.sp.getString("cfg", "{}"), object : TypeToken<Map<String, String>>() {}.type))
        } catch (e: Exception) {}
        if (first) {
            fun r(n: String, e: String, vararg s: String) = Routine(uid(), n, e, s.map { Step(uid(), it) })
            routines.addAll(listOf(
                r("Morning", "", "Make the bed", "Bathroom & shower", "Workout", "Breakfast", "Take medicines"),
                r("Commute", "", "Carry ID, keys & charger", "Start podcast / playlist", "Check today's plan"),
                r("Wind down", "", "Pack bag for tomorrow", "Review tomorrow's plan", "Phone on charge, screens off")
            ))
            cfg["addr"] = "sir"; cfg["morningPkg"] = "com.metrolist.music"; cfg["commutePkg"] = "com.metrolist.music"
            cfg["windTime"] = "22:30"; cfg["nudgeTime"] = "08:00"
            save(); saveCfg()
        }
        ready = true
    }

    fun save() {
        Store.put("routines", routines.toList()); Store.put("tasks", tasks.toList()); Store.put("alarms", alarms.toList())
        Store.put("rems", rems.toList()); Store.put("birthdays", birthdays.toList()); Store.put("bills", bills.toList()); Store.put("rules", rules.toList()); Store.put("shop", shop.toList()); Store.put("classes", classes.toList()); Store.put("places", places.toList()); Store.put("marks", marks.toList().takeLast(2500))
        appCtx?.let { try { TaskWidget.refresh(it) } catch (e: Exception) {} }
    }
    fun reload(c: Context) {
        ready = false; routines.clear(); tasks.clear(); alarms.clear(); rems.clear(); places.clear(); marks.clear(); birthdays.clear(); bills.clear(); rules.clear(); shop.clear(); classes.clear(); cfg.clear(); load(c)
    }
    fun saveCfg() = Store.put("cfg", cfg.toMap())
    fun mark(k: String) { if (!marks.contains(k)) marks.add(k); save() }
    fun toggle(k: String) { if (!marks.remove(k)) marks.add(k); save() }
    fun toggleTask(id: String) {
        val i = tasks.indexOfFirst { it.id == id }; if (i < 0) return
        val t = tasks[i]; tasks[i] = t.copy(done = !t.done, doneAt = if (!t.done) System.currentTimeMillis() else 0); save()
    }
    fun updRoutine(id: String, f: (Routine) -> Routine) {
        val i = routines.indexOfFirst { it.id == id }; if (i >= 0) { routines[i] = f(routines[i]); save() }
    }
}

fun uid() = java.util.UUID.randomUUID().toString().take(8)
fun cfg(k: String, d: String = "") = DB.cfg[k]?.takeIf { it.isNotBlank() } ?: d
fun today() = LocalDate.now().toString()
fun stepKey(d: String, id: String) = "s|$d|$id"
fun medKey(d: String, id: String) = "m|$d|$id"
fun has(c: Context, p: String) = ContextCompat.checkSelfPermission(c, p) == PackageManager.PERMISSION_GRANTED

fun fullOn(r: Routine, d: LocalDate) = r.steps.isNotEmpty() && r.steps.all { DB.marks.contains(stepKey(d.toString(), it.id)) }
fun streak(r: Routine): Int {
    var d = LocalDate.now(); if (!fullOn(r, d)) d = d.minusDays(1)
    var n = 0
    while (fullOn(r, d) && n < 365) { n++; d = d.minusDays(1) }
    return n
}
