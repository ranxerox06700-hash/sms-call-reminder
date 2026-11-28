package com.example.reminder

object AlertState {
    private val active = LinkedHashMap<String, String>()

    @Synchronized fun add(key: String, label: String) { active[key] = label }
    @Synchronized fun remove(key: String) { active.remove(key) }
    @Synchronized fun clear() { active.clear() }
    @Synchronized fun count(): Int = active.size
    @Synchronized fun labels(): String = active.values.distinct().joinToString(", ")
}
