package com.hernan.mtgscanner

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.driver.bundled.SQLITE_OPEN_READONLY
import com.hernan.mtgscanner.data.Catalog
import com.hernan.mtgscanner.data.CollectionStore
import com.hernan.mtgscanner.data.Db
import com.hernan.mtgscanner.data.Prefs
import java.io.File

/** El catálogo de la app (app/src/main/assets), abierto una vez para todas las pruebas, solo para leer. */
val testCatalog: Catalog by lazy {
    val file = listOf("../app/src/main/assets", "app/src/main/assets").map { File(it, Catalog.FILE_NAME) }.first { it.exists() }
    Catalog(BundledSQLiteDriver().open(file.path, SQLITE_OPEN_READONLY))
}

/** Un fichero de base de datos nuevo (aún sin crear) para una prueba. */
fun tempDbFile(): File = File.createTempFile("collection", ".db").apply { delete(); deleteOnExit() }

/** Una colección sobre SQLite real en [file]. */
fun testStore(file: File) = CollectionStore(Db(BundledSQLiteDriver().open(file.path)))

/** Preferencias en memoria. */
class MemoryPrefs : Prefs {
    private val map = HashMap<String, Any?>()
    override fun getString(key: String, default: String?) = if (key in map) map[key] as String? else default
    override fun getLong(key: String, default: Long) = map[key] as Long? ?: default
    override fun getInt(key: String, default: Int) = map[key] as Int? ?: default
    override fun getBoolean(key: String, default: Boolean) = map[key] as Boolean? ?: default
    override fun edit(): Prefs.Editor = object : Prefs.Editor {
        override fun putString(key: String, value: String?) = apply { map[key] = value }
        override fun putLong(key: String, value: Long) = apply { map[key] = value }
        override fun putInt(key: String, value: Int) = apply { map[key] = value }
        override fun putBoolean(key: String, value: Boolean) = apply { map[key] = value }
        override fun remove(key: String) = apply { map.remove(key) }
        override fun clear() = apply { map.clear() }
        override fun apply() {}
    }
}
