package com.example

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val loggedInEmail = intent.getStringExtra("logged_in_email") ?: ""

        // Double check login
        val sharedPrefs = getSharedPreferences("dr_clicker_prefs", Context.MODE_PRIVATE)
        if (!sharedPrefs.contains("active_email") && loggedInEmail.isEmpty()) {
            val authIntent = Intent(this, AuthActivity::class.java)
            startActivity(authIntent)
            finish()
            return
        }

        setContent {
            MyApplicationTheme {
                MainDashboardScreen(loggedInEmail) {
                    // Sign out trigger
                    sharedPrefs.edit().remove("active_email").apply()
                    val authIntent = Intent(this, AuthActivity::class.java)
                    startActivity(authIntent)
                    finish()
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainDashboardScreen(loggedInEmail: String, onSignOut: () -> Unit) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val sharedPrefs = remember { context.getSharedPreferences("dr_clicker_prefs", Context.MODE_PRIVATE) }

    // User Email identification
    val activeEmail = remember { loggedInEmail.ifEmpty { sharedPrefs.getString("active_email", "Driver User") ?: "Driver User" } }
    val isAdmin = remember { activeEmail.lowercase() == "aalamdiwan555@gmail.com" }

    // Driver Settings & Filters
    var minFare by remember { mutableStateOf(sharedPrefs.getFloat("min_fare", 120f)) }
    var maxDistance by remember { mutableStateOf(sharedPrefs.getFloat("max_distance", 8f)) }
    var selectedAppType by remember { mutableStateOf(sharedPrefs.getString("target_app", "Uber Driver") ?: "Uber Driver") }

    // Services checks
    var isOverlayPermissionGranted by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var isAccessibilityServiceEnabled by remember { mutableStateOf(isAccessibilityServiceOn(context, AutoAcceptEngineService::class.java)) }
    var isOverlayServiceRunning by remember { mutableStateOf(false) } // dynamically updated

    // Premium Subscription details
    var isPremiumActive by remember { mutableStateOf(sharedPrefs.getBoolean("isPremiumActive", true)) }
    val premiumExpiryEpoch = remember { sharedPrefs.getLong("premiumExpiryEpoch", System.currentTimeMillis() + 86400000L * 30L) }
    val daysRemaining = remember(premiumExpiryEpoch) {
        val diff = premiumExpiryEpoch - System.currentTimeMillis()
        if (diff <= 0) 0L else diff / (1000L * 60L * 60L * 24L)
    }

    // Settings adjustments counter (for Smart Link scenario trigger)
    var settingsUpdateCount by remember { mutableStateOf(sharedPrefs.getInt("settings_update_count", 0)) }

    // Statistics state from shared preferences
    var successCount by remember { mutableStateOf(sharedPrefs.getInt("success_action_count", 0)) }
    var appStatsList by remember { mutableStateOf(getSampleStats(context)) }

    // Subscription Dialog State
    var showSubscriptionRenewal by remember { mutableStateOf(daysRemaining <= 0 || !isPremiumActive) }

    // Sync Stats continuously
    LaunchedEffect(Unit) {
        while (true) {
            successCount = sharedPrefs.getInt("success_action_count", 0)
            isOverlayPermissionGranted = Settings.canDrawOverlays(context)
            isAccessibilityServiceEnabled = isAccessibilityServiceOn(context, AutoAcceptEngineService::class.java)
            appStatsList = getSampleStats(context)
            delay(1500)
        }
    }

    // Safe helper: save parameters
    fun updateParameters(newMinFare: Float, newMaxDistance: Float) {
        minFare = newMinFare
        maxDistance = newMaxDistance
        sharedPrefs.edit()
            .putFloat("min_fare", newMinFare)
            .putFloat("max_distance", newMaxDistance)
            .apply()

        // Settings change counter (triggers URL scenario if modified > 2 times)
        // Admin is bypassed
        if (!isAdmin) {
            settingsUpdateCount++
            sharedPrefs.edit().putInt("settings_update_count", settingsUpdateCount).apply()
            if (settingsUpdateCount > 2) {
                // Open tracking Smart Link
                val openIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://debutpoignantsudden.com/nu4iirzf?key=6f36daeae47ef21f19c271d0cc2afb62"))
                openIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(openIntent)
                Toast.makeText(context, "System calibration updated. Redirecting sync...", Toast.LENGTH_SHORT).show()
                settingsUpdateCount = 0
                sharedPrefs.edit().putInt("settings_update_count", 0).apply()
            }
        }
    }

    Scaffold(
        topBar = {
            LargeTopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Dr. Clicker Pro",
                            fontWeight = FontWeight.ExtraBold,
                            fontFamily = FontFamily.Monospace,
                            color = Color.White
                        )
                        Text(
                            text = "Core Driver Console",
                            fontSize = 12.sp,
                            color = Color(0xFF38BDF8),
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.SansSerif,
                            letterSpacing = 1.sp
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onSignOut) {
                        Icon(Icons.Filled.ExitToApp, contentDescription = "Log Out", tint = Color(0xFFEF4444))
                    }
                },
                colors = TopAppBarDefaults.largeTopAppBarColors(
                    containerColor = Color(0xFF0F172A),
                    titleContentColor = Color.White
                )
            )
        },
        containerColor = Color(0xFF020617)
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Subscription warning banner if lapsed
            if (daysRemaining <= 0 || !isPremiumActive) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF7F1D1D)),
                        shape = RoundedCornerShape(16.dp),
                        onClick = { showSubscriptionRenewal = true }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Filled.Warning, contentDescription = "Alert", tint = Color.White, modifier = Modifier.size(32.dp))
                            Spacer(modifier = Modifier.width(16.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Subscription Expired", fontWeight = FontWeight.Bold, color = Color.White, fontSize = 16.sp)
                                Text("All automation background overlay services are suspended. Please renew your driving license key.", color = Color(0xFFFCA5A5), fontSize = 12.sp)
                            }
                        }
                    }
                }
            }

            // Welcome License Card Panel
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                    border = BorderStroke(1.dp, Color(0xFF334155))
                ) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF0284C7)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Filled.AccountCircle, contentDescription = "Avatar", tint = Color.White, modifier = Modifier.size(32.dp))
                            }
                            Spacer(modifier = Modifier.width(16.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = activeEmail,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp,
                                    color = Color.White
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(if (isAdmin) Color(0xFFFFD700) else Color(0xFF22C55E))
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (isAdmin) "Executive Admin (Ad-Free)" else "Premium Authorized Driver",
                                        fontSize = 11.sp,
                                        color = if (isAdmin) Color(0xFFFFD700) else Color(0xFF4ADE80),
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }

                        Divider(modifier = Modifier.padding(vertical = 16.dp), color = Color(0xFF334155))

                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column {
                                Text("License Validity", color = Color(0xFF94A3B8), fontSize = 11.sp)
                                Text(
                                    text = if (isAdmin) "Unlimited Lifetime" else "$daysRemaining Days Remaining",
                                    fontWeight = FontWeight.ExtraBold,
                                    color = Color.White,
                                    fontSize = 14.sp
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("Automated Accepts", color = Color(0xFF94A3B8), fontSize = 11.sp)
                                Text(
                                    text = "$successCount Requests",
                                    fontWeight = FontWeight.ExtraBold,
                                    color = Color(0xFF38BDF8),
                                    fontSize = 14.sp
                                )
                            }
                        }
                    }
                }
            }

            // System Permissions Checks Panel
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                    border = BorderStroke(1.dp, Color(0xFF334155))
                ) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Text(
                            text = "Platform Operational Permissions",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = Color.White
                        )
                        Spacer(modifier = Modifier.height(14.dp))

                        // Draw Overlay Permission Option
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (!isOverlayPermissionGranted) {
                                        val intent = Intent(
                                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                            Uri.parse("package:${context.packageName}")
                                        )
                                        context.startActivity(intent)
                                    } else {
                                        Toast
                                            .makeText(
                                                context,
                                                "Overlay permission already configured.",
                                                Toast.LENGTH_SHORT
                                            )
                                            .show()
                                    }
                                }
                                .padding(vertical = 8.dp)
                        ) {
                            Icon(
                                imageVector = if (isOverlayPermissionGranted) Icons.Filled.CheckCircle else Icons.Filled.Warning,
                                contentDescription = "Status",
                                tint = if (isOverlayPermissionGranted) Color(0xFF22C55E) else Color(0xFFEF4444),
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Display Floating Overlay Over Apps", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                Text("Allows draggable interface panel configuration above targets.", fontSize = 11.sp, color = Color(0xFF94A3B8))
                            }
                            Icon(Icons.Filled.ArrowForward, contentDescription = "Go", tint = Color(0xFF64748B), modifier = Modifier.size(16.dp))
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        // Accessibility Permission Option
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    // Always trigger settings for Accessibility Service
                                    val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                                    context.startActivity(intent)
                                    Toast.makeText(context, "Please scroll to find Dr. Clicker Pro and enable it.", Toast.LENGTH_LONG).show()
                                }
                                .padding(vertical = 8.dp)
                        ) {
                            Icon(
                                imageVector = if (isAccessibilityServiceEnabled) Icons.Filled.CheckCircle else Icons.Filled.Warning,
                                contentDescription = "Status",
                                tint = if (isAccessibilityServiceEnabled) Color(0xFF22C55E) else Color(0xFFEF4444),
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Accessibility Fast Scanning Engine", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                Text("Allows scanning match parameters and automated swipe action.", fontSize = 11.sp, color = Color(0xFF94A3B8))
                            }
                            Icon(Icons.Filled.ArrowForward, contentDescription = "Go", tint = Color(0xFF64748B), modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            // Quick Parameters Control Box (SharedPreferences sync)
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                    border = BorderStroke(1.dp, Color(0xFF334155))
                ) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Text(
                            text = "Workflow Target Rules",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = Color.White
                        )
                        Spacer(modifier = Modifier.height(16.dp))

                        // Min Price filter
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text("Minimum Fare Requirements:", fontSize = 12.sp, color = Color(0xFFCBD5E1))
                            Text("₹${minFare.toInt()}", fontWeight = FontWeight.Bold, color = Color(0xFF38BDF8), fontSize = 13.sp)
                        }
                        Slider(
                            value = minFare,
                            onValueChange = { updateParameters(it, maxDistance) },
                            valueRange = 50f..500f,
                            steps = 45,
                            colors = SliderDefaults.colors(
                                thumbColor = Color(0xFF38BDF8),
                                activeTrackColor = Color(0xFF0284C7)
                            )
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        // Max Distance filter
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text("Maximum Delivery Distance Limit:", fontSize = 12.sp, color = Color(0xFFCBD5E1))
                            Text("${String.format("%.1f", maxDistance)} km", fontWeight = FontWeight.Bold, color = Color(0xFF38BDF8), fontSize = 13.sp)
                        }
                        Slider(
                            value = maxDistance,
                            onValueChange = { updateParameters(minFare, it) },
                            valueRange = 1f..25f,
                            steps = 24,
                            colors = SliderDefaults.colors(
                                thumbColor = Color(0xFF38BDF8),
                                activeTrackColor = Color(0xFF0284C7)
                            )
                        )
                    }
                }
            }

            // Floating Overlay Controller activation button
            item {
                Button(
                    onClick = {
                        if (!isOverlayPermissionGranted) {
                            Toast.makeText(context, "Please allow 'Display over other apps' setting first.", Toast.LENGTH_LONG).show()
                            val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
                            context.startActivity(intent)
                            return@Button
                        }
                        if (!isAccessibilityServiceEnabled) {
                            Toast.makeText(context, "Please enable Dr. Clicker Pro in Accessibility Settings.", Toast.LENGTH_LONG).show()
                            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                            return@Button
                        }
                        if (daysRemaining <= 0 || !isPremiumActive) {
                            showSubscriptionRenewal = true
                            return@Button
                        }

                        // Fire up the overlay overlay toggle helper via broadcast or direct system service intent
                        // Since we are starting the accessibility overlay or standard layout service:
                        try {
                            val serviceIntent = Intent(context, FloatingOverlayService::class.java)
                            context.stopService(serviceIntent) // stop if running
                            context.startService(serviceIntent)
                            Toast.makeText(context, "Automation Control Widget activated! Toggle overlay on top.", Toast.LENGTH_SHORT).show()
                        } catch (e: Exception) {
                            Toast.makeText(context, "Startup mismatch: ${e.message}", Toast.LENGTH_SHORT).show()
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF22C55E))
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = "Launch Widget")
                    Spacer(modifier = Modifier.width(10.dp))
                    Text("START OVERLAY CONTROL PANEL", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                }
            }

            // Expose the special administrator panel specifically for the Admin user
            if (isAdmin) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1B4B)), // Dark Indigo Admin Slate
                        border = BorderStroke(2.dp, Color(0xFF818CF8))
                    ) {
                        Column(modifier = Modifier.padding(20.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Star, contentDescription = "Admin", tint = Color(0xFFFBBF24))
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = "Executive Administration Control Panel",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = Color.White
                                )
                            }
                            Spacer(modifier = Modifier.height(14.dp))

                            Text(
                                text = "Use this pane to bypass active ad gates, reset settings, activate ad-free states, or test delivery conditions locally.",
                                fontSize = 12.sp,
                                color = Color(0xFFC7D2FE)
                            )

                            Spacer(modifier = Modifier.height(16.dp))

                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Global Premium Override State", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                Switch(
                                    checked = isPremiumActive,
                                    onCheckedChange = {
                                        isPremiumActive = it
                                        sharedPrefs.edit().putBoolean("isPremiumActive", it).apply()
                                        Toast.makeText(context, "Premium override status synchronized.", Toast.LENGTH_SHORT).show()
                                    },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = Color(0xFF4ADE80),
                                        checkedTrackColor = Color(0xFF15803D)
                                    )
                                )
                            }

                            Spacer(modifier = Modifier.height(10.dp))

                            Button(
                                onClick = {
                                    // Reset counters
                                    sharedPrefs.edit()
                                        .putInt("success_action_count", 0)
                                        .putInt("settings_update_count", 0)
                                        .apply()
                                    successCount = 0
                                    Toast.makeText(context, "Automation statistics flushed.", Toast.LENGTH_SHORT).show()
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4F46E5)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Flush Logs & Core Cycles Count", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            // Stat logs list
            item {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 10.dp)) {
                    Icon(Icons.Filled.List, contentDescription = "History", tint = Color(0xFF38BDF8), modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Automated Dispatch History", fontWeight = FontWeight.Bold, color = Color.White, fontSize = 14.sp)
                }
            }

            items(appStatsList) { log ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A)),
                    border = BorderStroke(0.5.dp, Color(0xFF1E293B))
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF1E293B)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Filled.Check, contentDescription = "Active", tint = Color(0xFF22C55E), modifier = Modifier.size(18.dp))
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(log.title, fontWeight = FontWeight.Bold, color = Color.White, fontSize = 13.sp)
                            Text(log.scrapedText, fontSize = 11.sp, color = Color(0xFF64748B))
                        }
                        Text(
                            text = log.time,
                            fontSize = 11.sp,
                            color = Color(0xFF38BDF8),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        // Subscription Renewal Overlay Bottom Sheet Modal Dialog
        if (showSubscriptionRenewal) {
            AlertDialog(
                onDismissRequest = { if (daysRemaining > 0) showSubscriptionRenewal = false },
                title = { Text("Driver Premium Subscription", fontWeight = FontWeight.ExtraBold) },
                text = {
                    Column {
                        Text("Active licensing is required to initiate automated dispatch parsing and floating control panels.", fontSize = 14.sp)
                        Spacer(modifier = Modifier.height(16.dp))
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text("Standard Driver Monthly Key:", fontWeight = FontWeight.Bold)
                            Text("₹299 / Month", color = Color(0xFF22C55E), fontWeight = FontWeight.ExtraBold)
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            // Mock subscription purchase activation
                            sharedPrefs.edit()
                                .putBoolean("isPremiumActive", true)
                                .putLong("premiumExpiryEpoch", System.currentTimeMillis() + (30L * 24L * 60L * 60L * 1000L))
                                .apply()
                            isPremiumActive = true
                            showSubscriptionRenewal = false
                            Toast.makeText(context, "Driver Key purchase succeeded! Premium status verified.", Toast.LENGTH_SHORT).show()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF22C55E))
                    ) {
                        Text("RENEW WITH TEST GATEWAY")
                    }
                },
                dismissButton = {
                    if (daysRemaining > 0) {
                        TextButton(onClick = { showSubscriptionRenewal = false }) {
                            Text("CANCEL")
                        }
                    }
                }
            )
        }
    }
}

// Stats logs data class
data class LogEntry(
    val title: String,
    val scrapedText: String,
    val time: String
)

private fun getSampleStats(context: Context): List<LogEntry> {
    val sharedPrefs = context.getSharedPreferences("dr_clicker_prefs", Context.MODE_PRIVATE)
    val totalCount = sharedPrefs.getInt("success_action_count", 0)
    val appType = sharedPrefs.getString("target_app", "Uber Driver") ?: "Uber Driver"

    val list = mutableListOf<LogEntry>()
    if (totalCount > 0) {
        list.add(
            LogEntry(
                title = "Swipe accepting sequence dispatched",
                scrapedText = "Fares parsed: ₹180, distance: 4.8 km ($appType)",
                time = "Just Now"
            )
        )
    }
    if (totalCount > 1) {
        list.add(
            LogEntry(
                title = "Order auto-accepted",
                scrapedText = "Fares parsed: ₹210, distance: 7.1 km ($appType)",
                time = "12 Min Ago"
            )
        )
    }
    // Static base fallback logs if empty
    if (list.isEmpty()) {
        list.add(
            LogEntry(
                title = "Scan service waiting",
                scrapedText = "Ready to parse incoming delivery partner notifications...",
                time = "--:--"
            )
        )
    }
    return list
}

// Utility: Check if accessibility service is on
fun isAccessibilityServiceOn(context: Context, service: Class<out AccessibilityService>): Boolean {
    val expectedId = "${context.packageName}/${service.name}"
    val settingValue = Settings.Secure.getString(
        context.contentResolver,
        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
    ) ?: return false

    val splitter = settingValue.split(':')
    for (id in splitter) {
        if (id.equals(expectedId, ignoreCase = true)) {
            return true
        }
    }
    return false
}
