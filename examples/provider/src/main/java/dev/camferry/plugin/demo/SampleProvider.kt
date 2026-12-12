package dev.camferry.plugin.demo

import android.content.ContentProvider
import android.content.ContentValues
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import org.json.JSONObject

class SampleProvider : ContentProvider() {
    private val sessions = ConcurrentHashMap.newKeySet<String>()

    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val app = requireNotNull(context)
        val provider = requireNotNull(app.packageManager.resolveContentProvider(app.packageName, 0))
        app.enforceCallingPermission(requireNotNull(provider.readPermission), "CamFerry only")
        val args = requireNotNull(extras)
        val session = args.getString("session")
        val result =
            when (method) {
                "connect" -> {
                    require(args.getInt("api") == 1)
                    val id = UUID.randomUUID().toString()
                    sessions.add(id)
                    JSONObject()
                        .put("session", id)
                        .put("device", "demo")
                        .put("storage", "card")
                        .put("identityScope", "STABLE")
                        .toString()
                }
                "list" -> {
                    require(session != null && session in sessions)
                    if (args.getString("folder").isNullOrEmpty()) {
                        """{"folders":[{"title":"测试相册","id":"照片 A & B"}],"items":[]}"""
                    } else {
                        val start = args.getString("cursor")?.toIntOrNull() ?: 1
                        val end = minOf(2, start + args.getInt("limit", 1) - 1)
                        val items =
                            (start..end).joinToString(",") { index ->
                                val title = if (index == 1) "样例照片" else "样例照片二"
                                """{"title":"$title","kind":"PHOTO","assets":[
                        {"id":"$index","generation":"v1","variant":"preview","role":"PREVIEW","format":"JPG"},
                        {"id":"$index","generation":"v1","variant":"jpg","role":"ORIGINAL","format":"JPG"}]}"""
                            }
                        JSONObject("""{"folders":[],"items":[$items]}""")
                            .apply { if (end < 2) put("next", "2") }
                            .toString()
                    }
                }
                "close" -> {
                    sessions.remove(requireNotNull(session))
                    "{}"
                }
                else -> error("Unsupported method")
            }
        return Bundle().apply { putString("result", result) }
    }

    override fun openAssetFile(uri: Uri, mode: String): AssetFileDescriptor {
        require(mode == "r" && uri.path == "/asset")
        require(requireNotNull(uri.getQueryParameter("session")) in sessions)
        require(
            uri.getQueryParameter("id") in setOf("1", "2") &&
                uri.getQueryParameter("generation") == "v1"
        )
        require(
            uri.getQueryParameter("folder") == "照片 A & B" &&
                uri.getQueryParameter("variant") in setOf("jpg", "preview")
        )
        return requireNotNull(context).resources.openRawResourceFd(R.raw.sample)
    }

    override fun getType(uri: Uri) = "image/jpeg"

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ) = 0
}
