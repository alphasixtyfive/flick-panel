package app.flickpanel.config

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PanelStoreTest {
    private val original = mapOf(
        "layout" to "saved",
        "remote_name" to "Tablet",
        "remote_iv" to "iv",
        "remote_data" to "data",
        "pin_failures" to 2,
        "pin_wait" to 40L,
    )

    @Test fun onlyEmptyPreferencesCanStartNewSetup() {
        assertEquals(false, PanelStore(MemoryPreferences(emptyMap())).read().configured)
        for (partial in listOf(original, original + ("pin_hash" to 3), original + ("pin_hash" to ""))) {
            assertThrows(PanelStoreProblem::class.java) { PanelStore(MemoryPreferences(partial)).read() }
        }
    }

    @Test fun malformedLayoutDoesNotReplaceTheSetupPin() {
        val prefs = MemoryPreferences(mapOf("pin_hash" to "configured", "layout" to 123, "server" to false))
        val saved = PanelStore(prefs).read()
        assertEquals(true, saved.configured)
        assertEquals(true, saved.layoutUnreadable)
        assertEquals(null, saved.credentials)
        assertEquals(0, prefs.commits)
    }

    @Test fun failedLayoutChangeDoesNotLeakIntoAnUnrelatedSave() {
        val preferences = MemoryPreferences(original)
        val store = PanelStore(preferences)
        preferences.failNextCommit = true
        assertThrows(PanelStoreProblem::class.java) { store.save(PanelConfig()) }
        assertEquals(original, preferences.all)

        val id = store.deviceId()
        assertEquals(original + ("remote_device_id" to id), preferences.disk)
    }

    @Test fun failedUnlinkRestoresRemovedValuesEvenIfStorageStaysFull() {
        val preferences = MemoryPreferences(original)
        val store = PanelStore(preferences)
        preferences.failEveryCommit = true
        assertThrows(PanelStoreProblem::class.java) { store.clearRemote() }
        assertEquals(original, preferences.all)
        assertEquals(2, preferences.commits)
    }

    @Test fun thrownCommitDoesNotLeaveANewDeviceIdInMemory() {
        val preferences = MemoryPreferences(original)
        val store = PanelStore(preferences)
        preferences.throwNextCommit = true
        assertThrows(PanelStoreProblem::class.java) { store.deviceId() }
        assertEquals(original, preferences.all)
        assertEquals(original, preferences.disk)
    }

    @Test fun successfulSaveWritesOnce() {
        val preferences = MemoryPreferences(original)
        val store = PanelStore(preferences)
        store.clearRemote()
        assertEquals(original.filterKeys { !it.startsWith("remote_") }, preferences.disk)
        assertEquals(1, preferences.commits)
    }
}

/** Android applies memory changes before returning the result of the disk write. */
private class MemoryPreferences(initial: Map<String, Any>) : SharedPreferences {
    private val values = initial.toMutableMap()
    var failNextCommit = false
    var failEveryCommit = false
    var throwNextCommit = false
    var disk = initial
    var commits = 0
    override fun getAll(): MutableMap<String, *> = values.toMutableMap()
    override fun getString(key: String?, defValue: String?): String? = values[key] as? String ?: defValue
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
        (values[key] as? Set<String>)?.toMutableSet() ?: defValues
    override fun getInt(key: String?, defValue: Int): Int = values[key] as? Int ?: defValue
    override fun getLong(key: String?, defValue: Long): Long = values[key] as? Long ?: defValue
    override fun getFloat(key: String?, defValue: Float): Float = values[key] as? Float ?: defValue
    override fun getBoolean(key: String?, defValue: Boolean): Boolean = values[key] as? Boolean ?: defValue
    override fun contains(key: String?): Boolean = values.containsKey(key)
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    override fun edit(): SharedPreferences.Editor = Editor()

    private inner class Editor : SharedPreferences.Editor {
        private val edits = mutableMapOf<String, Any?>()
        private var clearAll = false
        private fun put(key: String?, value: Any?): SharedPreferences.Editor = apply { edits[requireNotNull(key)] = value }
        override fun putString(key: String?, value: String?): SharedPreferences.Editor = put(key, value)
        override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor = put(key, values?.toSet())
        override fun putInt(key: String?, value: Int): SharedPreferences.Editor = put(key, value)
        override fun putLong(key: String?, value: Long): SharedPreferences.Editor = put(key, value)
        override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = put(key, value)
        override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = put(key, value)
        override fun remove(key: String?): SharedPreferences.Editor = put(key, null)
        override fun clear(): SharedPreferences.Editor = apply { clearAll = true }
        override fun apply() { commit() }
        override fun commit(): Boolean {
            if (clearAll) values.clear()
            edits.forEach { (key, value) -> if (value == null) values.remove(key) else values[key] = value }
            commits++
            if (throwNextCommit) {
                throwNextCommit = false
                throw IllegalStateException("Storage unavailable")
            }
            val success = !failNextCommit && !failEveryCommit
            if (success) disk = values.toMap()
            failNextCommit = false
            return success
        }
    }
}
