package com.example.reminder

object AlertState {
    const val CATEGORY_SMS = "SMS"
    const val CATEGORY_CALL = "CALL"
    const val CATEGORY_OTHER = "OTHER"
    
    private data class Alert(val key: String, val label: String, val category: String)
    private val active = LinkedHashMap<String, Alert>()

    @Synchronized fun add(key: String, label: String, category: String = CATEGORY_OTHER) { 
        active[key] = Alert(key, label, category) 
    }
    @Synchronized fun remove(key: String) { active.remove(key) }
    @Synchronized fun clear() { active.clear() }
    @Synchronized fun count(): Int = active.size
    @Synchronized fun labels(): String = active.values.map { it.label }.distinct().joinToString(", ")
    @Synchronized fun countByCategory(category: String): Int = active.values.count { it.category == category }
    @Synchronized fun labelsByCategory(category: String): String = active.values.filter { it.category == category }.map { it.label }.distinct().joinToString(", ")
    @Synchronized fun hasSms(): Boolean = active.values.any { it.category == CATEGORY_SMS }
    @Synchronized fun hasCall(): Boolean = active.values.any { it.category == CATEGORY_CALL }
}
