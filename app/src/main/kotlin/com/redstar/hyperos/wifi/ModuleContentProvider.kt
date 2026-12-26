package com.redstar.hyperos.wifi

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Bundle

/** Read-only bridge. No network identifiers, device details or write methods are exported. */
class ModuleContentProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val context = context ?: return null
        val options = ModuleConfig.local(context)
        val value = when (method) {
            "get_options" -> options.encode()
            // Hosts still running 1.0.0 can read the master switch until reloaded.
            "get_enabled" -> if (options.enabled) 1 else 0
            else -> return null
        }
        return Bundle().apply { putInt("value", value) }
    }

    companion object {
        const val AUTHORITY = "com.redstar.hyperos.wifi.provider"
    }
}
