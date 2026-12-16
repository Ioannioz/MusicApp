package com.example.myapplication.model

import android.content.Context
import com.google.firebase.firestore.FirebaseFirestore
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class UpdateInfo(
    val latestVersionCode: Int,
    val latestVersionName: String,
    val updateUrl: String,
    val releaseNotes: String
)

object UpdateManager {

    fun checkForAppUpdate(context: Context, onResult: (UpdateInfo?) -> Unit) {
        val (currentVersionCode, currentVersionName) = try {
            @Suppress("DEPRECATION")
            val pInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            Pair(pInfo.versionCode, pInfo.versionName ?: "1.2")
        } catch (_: Exception) {
            Pair(1, "1.0")
        }

        val db = try { FirebaseFirestore.getInstance() } catch (_: Exception) { null }
        if (db != null) {
            db.collection("app_config").document("version").get()
                .addOnSuccessListener { doc ->
                    if (doc.exists()) {
                        val remoteCode = (doc.getLong("latestVersionCode") ?: 0L).toInt()
                        val remoteName = doc.getString("latestVersionName") ?: ""
                        val updateUrl = doc.getString("updateUrl") ?: "https://github.com/Ioannioz/MusicApp/releases"
                        val notes = doc.getString("releaseNotes") ?: "New updates available!"

                        if (remoteCode > currentVersionCode && remoteName != currentVersionName && remoteName.isNotEmpty()) {
                            onResult(UpdateInfo(remoteCode, remoteName, updateUrl, notes))
                            return@addOnSuccessListener
                        }
                    }
                    checkGitHubReleasesFallback(currentVersionCode, currentVersionName, onResult)
                }
                .addOnFailureListener {
                    checkGitHubReleasesFallback(currentVersionCode, currentVersionName, onResult)
                }
        } else {
            checkGitHubReleasesFallback(currentVersionCode, currentVersionName, onResult)
        }
    }

    private fun checkGitHubReleasesFallback(currentCode: Int, currentName: String, onResult: (UpdateInfo?) -> Unit) {
        Thread {
            try {
                val url = URL("https://api.github.com/repos/Ioannioz/MusicApp/releases/latest")
                val conn = url.openConnection() as HttpURLConnection
                conn.connectTimeout = 4000
                conn.readTimeout = 4000
                conn.requestMethod = "GET"
                conn.setRequestProperty("Accept", "application/vnd.github+json")

                if (conn.responseCode == 200) {
                    val body = conn.inputStream.bufferedReader().readText()
                    val json = JSONObject(body)
                    val tagName = json.optString("tag_name", "")
                    val notes = json.optString("body", "New features available!")
                    val htmlUrl = json.optString("html_url", "https://github.com/Ioannioz/MusicApp/releases")

                    val verStr = tagName.replace(Regex("[^0-9.]"), "").trim()

                    if (verStr.isNotEmpty() && verStr != currentName) {
                        val verParts = verStr.split(".")
                        val remoteCode = if (verParts.size >= 2) {
                            (verParts[0].toIntOrNull() ?: 1) * 10 + (verParts[1].toIntOrNull() ?: 0)
                        } else {
                            verStr.toIntOrNull() ?: (currentCode + 1)
                        }

                        if (remoteCode > currentCode) {
                            onResult(UpdateInfo(remoteCode, verStr, htmlUrl, notes))
                            return@Thread
                        }
                    }
                }
            } catch (_: Exception) {}
            onResult(null)
        }.start()
    }
}
