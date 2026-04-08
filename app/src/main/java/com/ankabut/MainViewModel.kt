package com.ankabut

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException

data class FcmNotification(
    val id: Long,
    val title: String,
    val body: String,
    val time: String,
    val navigationPath: String?
)

data class InAppNotification(
    val id: String,
    val notificationTypeCode: String,
    val renderedBody: String,
    val createdAt: String,
    val sentAt: String?,
    val status: String,
    val metadataUrl: String?
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = application.getSharedPreferences(AnkabutFirebaseService.PREF_NAME, Context.MODE_PRIVATE)

    // FCM State
    private val _fcmToken = MutableStateFlow(prefs.getString(AnkabutFirebaseService.KEY_FCM_TOKEN, ""))
    val fcmToken: StateFlow<String?> = _fcmToken.asStateFlow()

    private val _fcmNotifications = MutableStateFlow<List<FcmNotification>>(emptyList())
    val fcmNotifications: StateFlow<List<FcmNotification>> = _fcmNotifications.asStateFlow()

    // In-App State
    private val _bearerToken = MutableStateFlow(prefs.getString("inapp_bearer_token", ""))
    val bearerToken: StateFlow<String?> = _bearerToken.asStateFlow()

    private val _inAppLoading = MutableStateFlow(false)
    val inAppLoading: StateFlow<Boolean> = _inAppLoading.asStateFlow()

    private val _inAppError = MutableStateFlow("")
    val inAppError: StateFlow<String> = _inAppError.asStateFlow()

    private val _inAppNotifications = MutableStateFlow<List<InAppNotification>>(emptyList())
    val inAppNotifications: StateFlow<List<InAppNotification>> = _inAppNotifications.asStateFlow()
    
    private val _inAppTotalElements = MutableStateFlow(0)
    val inAppTotalElements: StateFlow<Int> = _inAppTotalElements.asStateFlow()
    
    private val _inAppTotalPages = MutableStateFlow(0)
    val inAppTotalPages: StateFlow<Int> = _inAppTotalPages.asStateFlow()
    
    private val _inAppPage = MutableStateFlow(0)
    val inAppPage: StateFlow<Int> = _inAppPage.asStateFlow()
    
    // Per-card/bulk loading state (e.g. "read-all", or specific ID)
    private val _inAppBusy = MutableStateFlow<String>("")
    val inAppBusy: StateFlow<String> = _inAppBusy.asStateFlow()

    private val client = OkHttpClient()
    private val apiUrl = "http://10.0.2.2:8080/api/v1/public/notifications/in-app" // 10.0.2.2 is localhost for Android emulator

    init {
        // Init FCM token if missing
        if (_fcmToken.value.isNullOrEmpty()) {
            FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
                if (task.isSuccessful) {
                    val token = task.result
                    updateFcmToken(token)
                }
            }
        }
        
        if (!_bearerToken.value.isNullOrEmpty()) {
            fetchInAppNotifications(0)
        }
    }

    fun updateFcmToken(token: String) {
        prefs.edit().putString(AnkabutFirebaseService.KEY_FCM_TOKEN, token).apply()
        _fcmToken.value = token
    }

    fun addFcmNotification(title: String, body: String, navPath: String?) {
        val time = java.text.SimpleDateFormat("hh:mm a", java.util.Locale.getDefault()).format(java.util.Date())
        val newNotif = FcmNotification(System.currentTimeMillis(), title, body, time, navPath)
        _fcmNotifications.value = listOf(newNotif) + _fcmNotifications.value
    }
    
    fun clearFcmNotifications() {
        _fcmNotifications.value = emptyList()
    }

    fun saveBearerToken(token: String) {
        val trimmed = token.trim()
        prefs.edit().putString("inapp_bearer_token", trimmed).apply()
        _bearerToken.value = trimmed
        fetchInAppNotifications(0)
    }

    fun clearBearerToken() {
        prefs.edit().remove("inapp_bearer_token").apply()
        _bearerToken.value = ""
        _inAppNotifications.value = emptyList()
        _inAppTotalElements.value = 0
        _inAppTotalPages.value = 0
        _inAppError.value = ""
    }

    fun clearInAppError() {
        _inAppError.value = ""
    }

    fun fetchInAppNotifications(pageNum: Int) {
        val token = _bearerToken.value
        if (token.isNullOrEmpty()) {
            _inAppError.value = "Please enter your Bearer token first."
            return
        }

        _inAppLoading.value = true
        _inAppError.value = ""

        viewModelScope.launch(Dispatchers.IO) {
            val request = Request.Builder()
                .url("$apiUrl?page=$pageNum&size=20")
                .addHeader("Authorization", "Bearer $token")
                .addHeader("Content-Type", "application/json")
                .build()

            try {
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        _inAppError.value = "HTTP ${response.code}: ${response.message}"
                        _inAppLoading.value = false
                        return@launch
                    }

                    val responseBody = response.body?.string() ?: ""
                    val json = JSONObject(responseBody)
                    
                    if (json.optBoolean("success")) {
                        val dataObj = json.getJSONObject("data")
                        _inAppTotalElements.value = dataObj.optInt("totalElements")
                        _inAppTotalPages.value = dataObj.optInt("totalPages")
                        _inAppPage.value = pageNum
                        
                        val contentArray = dataObj.optJSONArray("content")
                        val list = mutableListOf<InAppNotification>()
                        if (contentArray != null) {
                            for (i in 0 until contentArray.length()) {
                                val item = contentArray.getJSONObject(i)
                                
                                val metadata = item.optJSONObject("metadata")
                                val metadataUrl = metadata?.optString("screen") ?: metadata?.optString("request_id")
                                
                                list.add(
                                    InAppNotification(
                                        id = item.optString("id"),
                                        notificationTypeCode = item.optString("notificationTypeCode", "info"),
                                        renderedBody = item.optString("renderedBody", ""),
                                        createdAt = item.optString("createdAt", ""),
                                        sentAt = if (item.isNull("sentAt")) null else item.optString("sentAt"),
                                        status = item.optString("status", "UNKNOWN"),
                                        metadataUrl = metadataUrl?.takeIf { it.isNotEmpty() }
                                    )
                                )
                            }
                        }
                        _inAppNotifications.value = list
                    } else {
                        _inAppError.value = "API returned success: false"
                    }
                }
            } catch (e: IOException) {
                _inAppError.value = "Failed to fetch notifications: ${e.message}"
            } finally {
                _inAppLoading.value = false
            }
        }
    }

    fun inAppCardAction(id: String, action: String) { // action = "read" or "dismiss"
        val token = _bearerToken.value ?: return
        _inAppBusy.value = "${action}_$id"
        
        viewModelScope.launch(Dispatchers.IO) {
            val emptyBody = "".toRequestBody("application/json".toMediaType())
            val request = Request.Builder()
                .url("$apiUrl/$id/$action")
                .post(emptyBody)
                .addHeader("Authorization", "Bearer $token")
                .build()

            try {
                client.newCall(request).execute().use { response ->
                    if (response.isSuccessful) {
                        fetchInAppNotifications(_inAppPage.value)
                    }
                }
            } catch (e: Exception) {
                // Ignore error in silent background refresh
            } finally {
                _inAppBusy.value = ""
            }
        }
    }

    fun inAppBulkAction(action: String) { // action = "read-all" or "dismiss-all"
        val token = _bearerToken.value ?: return
        _inAppBusy.value = action
        
        viewModelScope.launch(Dispatchers.IO) {
            val emptyBody = "".toRequestBody("application/json".toMediaType())
            val request = Request.Builder()
                .url("$apiUrl/$action")
                .post(emptyBody)
                .addHeader("Authorization", "Bearer $token")
                .build()

            try {
                client.newCall(request).execute().use { response ->
                    if (response.isSuccessful) {
                        fetchInAppNotifications(_inAppPage.value)
                    } else {
                        _inAppError.value = "HTTP ${response.code} failed to $action"
                    }
                }
            } catch (e: Exception) {
                _inAppError.value = "Failed to $action: ${e.message}"
            } finally {
                _inAppBusy.value = ""
            }
        }
    }
}
