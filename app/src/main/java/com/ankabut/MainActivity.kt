package com.ankabut

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import com.ankabut.ui.theme.AnkabutTheme
import com.google.firebase.analytics.FirebaseAnalytics
import com.google.firebase.messaging.FirebaseMessaging
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : ComponentActivity() {
    private lateinit var firebaseAnalytics: FirebaseAnalytics

    // Request permission launcher for Android 13+
    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted: Boolean ->
        // Handle permission result
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        firebaseAnalytics = FirebaseAnalytics.getInstance(this)
        
        askNotificationPermission()
        // Emit one startup analytics event that can be used as an IAM trigger.
        firebaseAnalytics.logEvent("iam_app_open", null)

        setContent {
            AnkabutTheme {
                val viewModel: MainViewModel = viewModel()
                
                // Register broadcast receiver to get FCM tokens and messages
                DisposableEffect(Unit) {
                    val context = this@MainActivity
                    val localBroadcastManager = LocalBroadcastManager.getInstance(context)
                    
                    val receiver = object : BroadcastReceiver() {
                        override fun onReceive(context: Context?, intent: Intent?) {
                            when (intent?.action) {
                                AnkabutFirebaseService.ACTION_NEW_TOKEN -> {
                                    val token = intent.getStringExtra(AnkabutFirebaseService.EXTRA_TOKEN)
                                    if (token != null) viewModel.updateFcmToken(token)
                                }
                                AnkabutFirebaseService.ACTION_FCM_MESSAGE -> {
                                    val title = intent.getStringExtra(AnkabutFirebaseService.EXTRA_TITLE) ?: "No Title"
                                    val body = intent.getStringExtra(AnkabutFirebaseService.EXTRA_BODY) ?: "No Body"
                                    val navPath = intent.getStringExtra(AnkabutFirebaseService.EXTRA_NAV_PATH)
                                    viewModel.addFcmNotification(title, body, navPath)
                                }
                            }
                        }
                    }
                    
                    val filter = IntentFilter().apply {
                        addAction(AnkabutFirebaseService.ACTION_NEW_TOKEN)
                        addAction(AnkabutFirebaseService.ACTION_FCM_MESSAGE)
                    }
                    localBroadcastManager.registerReceiver(receiver, filter)
                    
                    onDispose {
                        localBroadcastManager.unregisterReceiver(receiver)
                    }
                }

                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    MainScreen(viewModel)
                }
            }
        }
    }

    private fun askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
            ) {
                // Permission already granted
            } else if (shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
                // Explain to the user why you need the permission
                requestPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                // Directly ask for the permission
                requestPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}

@Composable
fun MainScreen(viewModel: MainViewModel) {
    var selectedTab by remember { mutableStateOf(0) }
    val tabs = listOf("FCM Dashboard", "In-App Notifications")

    Column(modifier = Modifier.fillMaxSize()) {
        // App Header
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF0F172A))
                .padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Notifications, contentDescription = null, tint = Color.White, modifier = Modifier.size(32.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Push Console", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Text("Firebase Cloud Messaging Dashboard", color = Color(0xFF94A3B8), fontSize = 12.sp)
                }
            }
        }

        // Tabs
        TabRow(
            selectedTabIndex = selectedTab,
            containerColor = Color(0xFF1E293B),
            contentColor = Color.White
        ) {
            tabs.forEachIndexed { index, title ->
                Tab(
                    selected = selectedTab == index,
                    onClick = { selectedTab = index },
                    text = { Text(title) }
                )
            }
        }

        // Content
        Box(modifier = Modifier.weight(1f).background(Color(0xFF0F172A)).padding(16.dp)) {
            when (selectedTab) {
                0 -> FcmDashboardContent(viewModel)
                1 -> InAppNotificationsContent(viewModel)
            }
        }
    }
}

@Composable
fun FcmDashboardContent(viewModel: MainViewModel) {
    val fcmToken by viewModel.fcmToken.collectAsState()
    val notifications by viewModel.fcmNotifications.collectAsState()
    val clipboardManager = LocalClipboardManager.current
    var isCopied by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        val context = LocalContext.current
        val analytics = remember { FirebaseAnalytics.getInstance(context) }

        Button(
            onClick = { analytics.logEvent("iam_test_event", null) },
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981)),
            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
        ) {
            Text("Send IAM Test Event")
        }

        // Token Card
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Lock, contentDescription = null, tint = Color(0xFF38BDF8))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Device Token", color = Color.White, fontWeight = FontWeight.Bold)
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = if (fcmToken.isNullOrEmpty()) "Retrieving secure token..." else fcmToken!!,
                    color = Color.White,
                    fontSize = 12.sp,
                    modifier = Modifier.background(Color(0xFF0F172A), RoundedCornerShape(8.dp)).padding(12.dp).fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(12.dp))
                if (!fcmToken.isNullOrEmpty()) {
                    Button(
                        onClick = {
                            clipboardManager.setText(AnnotatedString(fcmToken!!))
                            isCopied = true
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = if (isCopied) Color(0xFF10B981) else Color(0xFF38BDF8)),
                        modifier = Modifier.align(Alignment.End)
                    ) {
                        Icon(if (isCopied) Icons.Default.Check else Icons.Default.Build, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (isCopied) "Copied" else "Copy Token")
                    }
                }
            }
        }

        // Activity Stream
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Notifications, contentDescription = null, tint = Color.White)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Activity Stream", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                if (notifications.isNotEmpty()) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        "${notifications.size}", 
                        color = Color.White, 
                        modifier = Modifier.background(Color(0xFF38BDF8), RoundedCornerShape(12.dp)).padding(horizontal = 8.dp, vertical = 2.dp),
                        fontSize = 12.sp
                    )
                }
            }
            if (notifications.isNotEmpty()) {
                IconButton(onClick = { viewModel.clearFcmNotifications() }) {
                    Icon(Icons.Default.Delete, contentDescription = "Clear", tint = Color(0xFF94A3B8))
                }
            }
        }

        if (notifications.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.Info, contentDescription = null, tint = Color(0xFF94A3B8), modifier = Modifier.size(48.dp))
                    Spacer(modifier = Modifier.height(16.dp))
                    Text("No active alerts", color = Color.White, fontWeight = FontWeight.Bold)
                    Text("Real-time notifications will appear here", color = Color(0xFF94A3B8), fontSize = 14.sp)
                }
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(notifications) { notif ->
                    val context = LocalContext.current
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable {
                            notif.navigationPath?.let { url ->
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                context.startActivity(intent)
                            }
                        }
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(notif.title, color = Color.White, fontWeight = FontWeight.Bold)
                                Text(notif.time, color = Color(0xFF94A3B8), fontSize = 12.sp)
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(notif.body, color = Color(0xFFE2E8F0))
                            if (notif.navigationPath != null) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Text("Open →", color = Color(0xFF38BDF8), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InAppNotificationsContent(viewModel: MainViewModel) {
    val bearerToken by viewModel.bearerToken.collectAsState()
    val notifications by viewModel.inAppNotifications.collectAsState()
    val loading by viewModel.inAppLoading.collectAsState()
    val error by viewModel.inAppError.collectAsState()
    val totalElements by viewModel.inAppTotalElements.collectAsState()
    val totalPages by viewModel.inAppTotalPages.collectAsState()
    val currentPage by viewModel.inAppPage.collectAsState()
    val busyStatus by viewModel.inAppBusy.collectAsState()
    
    var tokenInput by remember { mutableStateOf(bearerToken ?: "") }

    Column(modifier = Modifier.fillMaxSize()) {
        // Token Card
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Person, contentDescription = null, tint = Color(0xFF38BDF8))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Bearer Token", color = Color.White, fontWeight = FontWeight.Bold)
                    if (!bearerToken.isNullOrEmpty()) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Saved", color = Color(0xFF10B981), fontSize = 12.sp, modifier = Modifier.background(Color(0x1A10B981), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp))
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = tokenInput,
                        onValueChange = { tokenInput = it },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text("Paste your bearer token here...", color = Color(0xFF64748B)) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedContainerColor = Color(0xFF0F172A),
                            unfocusedContainerColor = Color(0xFF0F172A),
                            unfocusedBorderColor = Color.Transparent,
                            focusedBorderColor = Color(0xFF38BDF8)
                        ),
                        singleLine = true
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = { viewModel.saveBearerToken(tokenInput) },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF38BDF8))
                    ) {
                        Text("Save & Fetch")
                    }
                }
                if (!bearerToken.isNullOrEmpty()) {
                    TextButton(onClick = { 
                        viewModel.clearBearerToken() 
                        tokenInput = ""
                    }, modifier = Modifier.align(Alignment.End)) {
                        Text("Clear", color = Color(0xFF94A3B8))
                    }
                }
            }
        }

        // Section header
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Notifications, contentDescription = null, tint = Color.White)
                Spacer(modifier = Modifier.width(8.dp))
                Text("In-App Notifications", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                if (!loading && totalElements > 0) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        "$totalElements", 
                        color = Color.White, 
                        modifier = Modifier.background(Color(0xFF38BDF8), RoundedCornerShape(12.dp)).padding(horizontal = 8.dp, vertical = 2.dp),
                        fontSize = 12.sp
                    )
                }
            }
            if (!bearerToken.isNullOrEmpty() && notifications.isNotEmpty()) {
                Row {
                    OutlinedButton(onClick = { viewModel.inAppBulkAction("read-all") }, modifier = Modifier.height(32.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Text("Read All", fontSize = 12.sp)
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    OutlinedButton(onClick = { viewModel.inAppBulkAction("dismiss-all") }, modifier = Modifier.height(32.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Text("Dismiss All", fontSize = 12.sp, color = Color(0xFFEF4444))
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    IconButton(onClick = { viewModel.fetchInAppNotifications(currentPage) }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh", tint = Color.White)
                    }
                }
            }
        }

        // Error message
        if (error.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().background(Color(0x1AEF4444), RoundedCornerShape(8.dp)).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Warning, contentDescription = null, tint = Color(0xFFEF4444))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(error, color = Color(0xFFEF4444), fontSize = 14.sp)
                }
                IconButton(onClick = { viewModel.clearInAppError() }, modifier = Modifier.size(24.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = Color(0xFFEF4444))
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }

        if (loading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Color(0xFF38BDF8))
            }
        } else if (notifications.isEmpty() && !bearerToken.isNullOrEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.Email, contentDescription = null, tint = Color(0xFF94A3B8), modifier = Modifier.size(48.dp))
                    Spacer(modifier = Modifier.height(16.dp))
                    Text("No notifications yet", color = Color.White, fontWeight = FontWeight.Bold)
                    Text("Your in-app notifications will appear here", color = Color(0xFF94A3B8), fontSize = 14.sp)
                }
            }
        } else {
            LazyColumn(modifier = Modifier.weight(1f)) {
                items(notifications) { notif ->
                    val colorMeta = when (notif.notificationTypeCode) {
                        "approval" -> Color(0xFF10B981)
                        "rejection" -> Color(0xFFEF4444)
                        else -> Color(0xFF6366F1)
                    }
                    val bgMeta = when (notif.notificationTypeCode) {
                        "approval" -> Color(0x1A10B981)
                        "rejection" -> Color(0x1AEF4444)
                        else -> Color(0x1A6366F1)
                    }
                    val labelMeta = when (notif.notificationTypeCode) {
                        "approval" -> "Approval"
                        "rejection" -> "Rejection"
                        else -> "Info"
                    }
                    val context = LocalContext.current
                    
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable {
                            notif.metadataUrl?.let { url ->
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                context.startActivity(intent)
                            }
                        }
                    ) {
                        Row(modifier = Modifier.fillMaxWidth()) {
                            Box(modifier = Modifier.width(4.dp).fillMaxHeight().background(colorMeta))
                            Column(modifier = Modifier.padding(16.dp).fillMaxWidth()) {
                                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = labelMeta,
                                        color = colorMeta,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.background(bgMeta, RoundedCornerShape(4.dp)).padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                    Row {
                                        TextButton(
                                            onClick = { viewModel.inAppCardAction(notif.id, "read") },
                                            enabled = notif.status != "READ",
                                            contentPadding = PaddingValues(0.dp)
                                        ) {
                                            Text(if (busyStatus == "read_${notif.id}") "..." else "Read", fontSize = 12.sp)
                                        }
                                        TextButton(
                                            onClick = { viewModel.inAppCardAction(notif.id, "dismiss") },
                                            enabled = notif.status != "DISMISSED",
                                            contentPadding = PaddingValues(0.dp)
                                        ) {
                                            Text(if (busyStatus == "dismiss_${notif.id}") "..." else "Dismiss", fontSize = 12.sp, color = Color(0xFF94A3B8))
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(notif.renderedBody, color = Color.White)
                                Spacer(modifier = Modifier.height(12.dp))
                                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Column {
                                        Text("Created: ${formatDateString(notif.createdAt)}", color = Color(0xFF94A3B8), fontSize = 10.sp)
                                        if (notif.sentAt != null) {
                                            Text("Sent: ${formatDateString(notif.sentAt)}", color = Color(0xFF94A3B8), fontSize = 10.sp)
                                        }
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        val statusColor = when (notif.status) {
                                            "SENT" -> Color(0xFF10B981)
                                            "READ" -> Color(0xFF6366F1)
                                            "DISMISSED" -> Color(0xFF64748B)
                                            else -> Color(0xFFF59E0B)
                                        }
                                        Text(
                                            text = notif.status,
                                            color = statusColor,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.background(statusColor.copy(alpha = 0.12f), RoundedCornerShape(12.dp)).padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            // Pagination
            if (totalPages > 1) {
                Row(modifier = Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { viewModel.fetchInAppNotifications(currentPage - 1) }, enabled = currentPage > 0) {
                        Text("Prev")
                    }
                    Text("Page ${currentPage + 1} of $totalPages", color = Color.White, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 16.dp))
                    TextButton(onClick = { viewModel.fetchInAppNotifications(currentPage + 1) }, enabled = currentPage < totalPages - 1) {
                        Text("Next")
                    }
                }
            }
        }
    }
}

private fun formatDateString(isoString: String): String {
    if (isoString.isBlank()) return "—"
    try {
        val parser = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSSSS", Locale.getDefault())
        val date = parser.parse(isoString) ?: return isoString
        val formatter = SimpleDateFormat("MMM d, yyyy hh:mm a", Locale.getDefault())
        return formatter.format(date)
    } catch (e: Exception) {
        return isoString
    }
}