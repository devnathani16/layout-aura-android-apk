package com.layoutaura.smsgateway

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Local-only SQLite key-value store on the phone.
 * Stores the user's ngrok authtoken strictly on-device (never sent to the server).
 */
class LocalVault(context: Context) : SQLiteOpenHelper(context, "local_vault.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS kv_store (k TEXT PRIMARY KEY, v TEXT NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    fun put(key: String, value: String) {
        val cv = ContentValues().apply {
            put("k", key)
            put("v", value)
        }
        writableDatabase.insertWithOnConflict("kv_store", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun get(key: String): String? {
        readableDatabase.rawQuery("SELECT v FROM kv_store WHERE k = ?", arrayOf(key)).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }

    fun remove(key: String) {
        writableDatabase.delete("kv_store", "k = ?", arrayOf(key))
    }

    fun clearAuth() {
        remove("device_token")
        remove("device_secret")
        remove("user_email")
    }
}
