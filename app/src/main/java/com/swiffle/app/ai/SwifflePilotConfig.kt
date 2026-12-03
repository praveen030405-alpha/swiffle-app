package com.swiffle.app.ai

import android.content.Context
import android.util.AtomicFile
import org.json.JSONObject
import java.io.File
import java.net.URI

object SwifflePilotConfig {
    private fun file(context: Context) = AtomicFile(File(context.noBackupFilesDir, "swiffle-ai-pilot.json"))
    private fun read(context: Context): JSONObject = runCatching {
        JSONObject(file(context).readFully().toString(Charsets.UTF_8))
    }.getOrElse { JSONObject() }

    fun endpoint(context: Context): String = read(context).optString("endpoint")
    fun token(context: Context): String = read(context).optString("token")

    fun save(context: Context, url: String, token: String) {
        val endpoint = url.trim().trimEnd('/')
        val invite = token.trim()
        if (endpoint.isBlank() && invite.isBlank()) {
            file(context).delete()
            return
        }
        val uri = runCatching { URI(endpoint) }.getOrNull()
        require(uri != null && uri.scheme == "https" && uri.host != null && uri.userInfo == null &&
            uri.query == null && uri.fragment == null && uri.path.isEmpty()) {
            "Enter the HTTPS pilot server address without a path."
        }
        require(invite.matches(Regex("[A-Za-z0-9_-]{32,128}"))) { "Enter a valid pilot invite token." }
        val target = file(context)
        val output = target.startWrite()
        try {
            output.write(JSONObject().put("endpoint", endpoint).put("token", invite).toString().toByteArray())
            target.finishWrite(output)
        } catch (error: Exception) {
            target.failWrite(output)
            throw error
        }
    }
}
