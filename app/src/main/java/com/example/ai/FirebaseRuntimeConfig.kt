package com.example.ai

import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import org.json.JSONObject
import java.io.File

private const val TAG = "FirebaseRuntimeConfig"
private const val RUNTIME_CONFIG_FILENAME = "runtime_google_services.json"
private const val MAX_CONFIG_BYTES = 256 * 1024

/**
 * Ensures FirebaseApp is initialized from bundled `google-services.json` resources first,
 * with a private app-scoped fallback (`filesDir/runtime_google_services.json`) so sideloaded
 * CI/GitHub builds that were compiled without `app/google-services.json` can still be
 * activated at runtime without embedding any credentials in source code.
 */
object FirebaseRuntimeConfig {

    @Synchronized
    fun ensureInitialized(context: Context): Boolean {
        val appContext = context.applicationContext
        if (FirebaseApp.getApps(appContext).isNotEmpty()) {
            return true
        }
        val fromResources = runCatching { FirebaseApp.initializeApp(appContext) }.getOrNull()
        if (fromResources != null || FirebaseApp.getApps(appContext).isNotEmpty()) {
            return true
        }

        val savedFile = File(appContext.filesDir, RUNTIME_CONFIG_FILENAME)
        if (!savedFile.exists() || !savedFile.isFile || savedFile.length() > MAX_CONFIG_BYTES) {
            return false
        }

        return runCatching {
            val raw = savedFile.readText(Charsets.UTF_8)
            val parsed = parseFirebaseOptions(raw, appContext.packageName).getOrThrow()
            FirebaseApp.initializeApp(appContext, parsed.first)
            Log.i(TAG, "Initialized FirebaseApp from private runtime google-services.json (project=${parsed.second}).")
            true
        }.getOrElse { err ->
            Log.w(TAG, "Failed to initialize FirebaseApp from runtime config: ${err.localizedMessage}")
            false
        }
    }

    @Synchronized
    fun importGoogleServicesJson(
        context: Context,
        rawJson: String,
        intent: Intent? = null
    ): Result<String> {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Paste the full contents of google-services.json."))
        }
        if (trimmed.toByteArray(Charsets.UTF_8).size > MAX_CONFIG_BYTES) {
            return Result.failure(IllegalArgumentException("google-services.json exceeds the 256 KB safety limit."))
        }

        val appContext = context.applicationContext
        val (options, projectId) = parseFirebaseOptions(trimmed, appContext.packageName).getOrElse {
            return Result.failure(it)
        }

        return runCatching {
            val target = File(appContext.filesDir, RUNTIME_CONFIG_FILENAME)
            target.writeText(trimmed, Charsets.UTF_8)
            target.setExecutable(false, false)

            if (FirebaseApp.getApps(appContext).isEmpty()) {
                FirebaseApp.initializeApp(appContext, options)
            }
            configureAppCheck(appContext, intent)
            projectId
        }
    }

    fun hasSavedRuntimeConfig(context: Context): Boolean {
        val file = File(context.applicationContext.filesDir, RUNTIME_CONFIG_FILENAME)
        return file.exists() && file.isFile && file.length() > 0L
    }

    private fun parseFirebaseOptions(rawJson: String, packageName: String): Result<Pair<FirebaseOptions, String>> {
        return runCatching {
            val root = JSONObject(rawJson)
            val projectInfo = root.optJSONObject("project_info")
                ?: throw IllegalArgumentException("Missing 'project_info' block in google-services.json.")

            val projectId = projectInfo.optString("project_id", "").trim()
            val projectNumber = projectInfo.optString("project_number", "").trim()
            val storageBucket = projectInfo.optString("storage_bucket", "").trim()
            val firebaseUrl = projectInfo.optString("firebase_url", "").trim()

            if (projectId.isEmpty() || projectId == "remixed-project-id") {
                throw IllegalArgumentException("Invalid or placeholder 'project_id' in google-services.json.")
            }

            val clients = root.optJSONArray("client")
                ?: throw IllegalArgumentException("Missing 'client' array in google-services.json.")

            var matchedClient: JSONObject? = null
            var fallbackClient: JSONObject? = null
            for (i in 0 until clients.length()) {
                val client = clients.optJSONObject(i) ?: continue
                if (fallbackClient == null) fallbackClient = client
                val pkg = client.optJSONObject("client_info")
                    ?.optJSONObject("android_client_info")
                    ?.optString("package_name", "")
                    .orEmpty()
                if (pkg.equals(packageName, ignoreCase = true)) {
                    matchedClient = client
                    break
                }
            }

            val selectedClient = matchedClient ?: fallbackClient
                ?: throw IllegalArgumentException("No Android client entry found in google-services.json.")

            val appId = selectedClient.optJSONObject("client_info")
                ?.optString("mobilesdk_app_id", "")
                .orEmpty()
                .trim()
            val apiKey = selectedClient.optJSONArray("api_key")
                ?.optJSONObject(0)
                ?.optString("current_key", "")
                .orEmpty()
                .trim()

            if (appId.isEmpty() || apiKey.isEmpty()) {
                throw IllegalArgumentException("Missing 'mobilesdk_app_id' or 'api_key' in google-services.json.")
            }

            val builder = FirebaseOptions.Builder()
                .setApplicationId(appId)
                .setApiKey(apiKey)
                .setProjectId(projectId)
            if (projectNumber.isNotEmpty()) builder.setGcmSenderId(projectNumber)
            if (storageBucket.isNotEmpty()) builder.setStorageBucket(storageBucket)
            if (firebaseUrl.isNotEmpty()) builder.setDatabaseUrl(firebaseUrl)

            builder.build() to projectId
        }
    }
}
