package com.example

import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.lifecycle.*
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import com.example.ui.theme.MyApplicationTheme

class FloatingOverlayService : Service(), LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner {

    private lateinit var windowManager: WindowManager
    private var overlayContainer: FrameLayout? = null

    // Lifecycle requirements for ComposeView
    private val mLifecycleRegistry = LifecycleRegistry(this)
    private val mViewModelStore = ViewModelStore()
    private val savedStateRegistryController = SavedStateRegistryController.create(this)

    override fun onCreate() {
        super.onCreate()
        mLifecycleRegistry.currentState = Lifecycle.State.CREATED
        savedStateRegistryController.performRestore(null)
        mLifecycleRegistry.currentState = Lifecycle.State.STARTED

        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        setupOverlayWindow()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        mLifecycleRegistry.currentState = Lifecycle.State.RESUMED
        return START_STICKY
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupOverlayWindow() {
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }

        val layoutFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            layoutFlag,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 100
            y = 300
        }

        overlayContainer = FrameLayout(this).apply {
            setViewTreeLifecycleOwner(this@FloatingOverlayService)
            setViewTreeViewModelStoreOwner(this@FloatingOverlayService)
            setViewTreeSavedStateRegistryOwner(this@FloatingOverlayService)
        }

        val composeView = ComposeView(this).apply {
            setContent {
                MyApplicationTheme {
                    FloatingWidgetUI(
                        onMinimize = {
                            stopSelf()
                        },
                        onDrag = { dx, dy ->
                            params.x = (params.x + dx.toInt()).coerceAtLeast(0)
                            params.y = (params.y + dy.toInt()).coerceAtLeast(0)
                            try {
                                windowManager.updateViewLayout(overlayContainer, params)
                            } catch (e: Exception) {
                                // ignore
                            }
                        }
                    )
                }
            }
        }

        // Add touch listener to allow dragging anywhere on the widget
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f

        composeView.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = (initialX + (event.rawX - initialTouchX).toInt()).coerceAtLeast(0)
                    params.y = (initialY + (event.rawY - initialTouchY).toInt()).coerceAtLeast(0)
                    try {
                        windowManager.updateViewLayout(overlayContainer, params)
                    } catch (e: Exception) {
                        // ignore
                    }
                    true
                }
                else -> false
            }
        }

        overlayContainer?.addView(composeView)

        try {
            windowManager.addView(overlayContainer, params)
        } catch (e: Exception) {
            Toast.makeText(this, "Could not launch widget: ${e.message}", Toast.LENGTH_LONG).show()
            stopSelf()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        mLifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        mViewModelStore.clear()
        try {
            overlayContainer?.let { windowManager.removeView(it) }
        } catch (e: Exception) {
            // ignore
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override val lifecycle: Lifecycle
        get() = mLifecycleRegistry

    override val viewModelStore: ViewModelStore
        get() = mViewModelStore

    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateRegistryController.savedStateRegistry
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FloatingWidgetUI(
    onMinimize: () -> Unit,
    onDrag: (Float, Float) -> Unit
) {
    val context = LocalContext.current
    val sharedPrefs = remember { context.getSharedPreferences("dr_clicker_prefs", Context.MODE_PRIVATE) }

    var isExpanded by remember { mutableStateOf(true) }
    var isEngineRunning by remember { mutableStateOf(sharedPrefs.getBoolean("is_engine_active", false)) }
    var minPriceConfig by remember { mutableStateOf(sharedPrefs.getFloat("min_fare", 120f).toInt()) }
    var maxDistanceConfig by remember { mutableStateOf(sharedPrefs.getFloat("max_distance", 8f).toInt()) }
    var activeAppSelector by remember { mutableStateOf(sharedPrefs.getString("target_app", "Uber Driver") ?: "Uber Driver") }
    val activeEmail = remember { sharedPrefs.getString("active_email", "Driver Profile") ?: "Driver Profile" }
    val isAdmin = remember { activeEmail.lowercase() == "aalamdiwan555@gmail.com" }

    var isDropdownExpanded by remember { mutableStateOf(false) }
    val targetAppOptions = listOf("Uber Driver", "Rapido Captain", "Ola Partner", "Custom App")

    // Sync variables continuously with local preferences
    LaunchedEffect(isExpanded) {
        minPriceConfig = sharedPrefs.getFloat("min_fare", 120f).toInt()
        maxDistanceConfig = sharedPrefs.getFloat("max_distance", 8f).toInt()
        activeAppSelector = sharedPrefs.getString("target_app", "Uber Driver") ?: "Uber Driver"
        isEngineRunning = sharedPrefs.getBoolean("is_engine_active", false)
    }

    Surface(
        modifier = Modifier
            .width(if (isExpanded) 220.dp else 120.dp)
            .wrapContentHeight()
            .border(1.5.dp, Color(0xFF38BDF8), RoundedCornerShape(16.dp)),
        shape = RoundedCornerShape(16.dp),
        color = Color(0xFF0F172A).copy(alpha = 0.95f),
        tonalElevation = 8.dp
    ) {
        Column {
            // Drag and minimize header row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                Color(0xFF0284C7),
                                Color(0xFF0F172A)
                            )
                        )
                    )
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
                        .clickable { isExpanded = !isExpanded }
                ) {
                    Icon(
                        imageVector = if (isEngineRunning) Icons.Default.CheckCircle else Icons.Default.PlayArrow,
                        contentDescription = "Active Status Indicator",
                        tint = if (isEngineRunning) Color(0xFF22C55E) else Color(0xFF94A3B8),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isExpanded) "DR. AUTOMATOR" else "DR. GO",
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        color = Color.White
                    )
                }

                Row {
                    IconButton(
                        onClick = { isExpanded = !isExpanded },
                        modifier = Modifier.size(24.dp)
                    ) {
                        Icon(
                            imageVector = if (isExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                            contentDescription = "Size adjust",
                            tint = Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    IconButton(
                        onClick = onMinimize,
                        modifier = Modifier.size(24.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close Widget Panel",
                            tint = Color(0xFFEF4444),
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }

            if (isExpanded) {
                Divider(color = Color(0xFF1E293B))

                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Parameters Display
                    Text(
                        text = "Condition: ≥ ₹$minPriceConfig | ≤ $maxDistanceConfig km",
                        fontSize = 9.sp,
                        color = Color(0xFF38BDF8),
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )

                    // Target App Selector
                    Box {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { isDropdownExpanded = true }
                                .border(1.dp, Color(0xFF334155), RoundedCornerShape(8.dp)),
                            shape = RoundedCornerShape(8.dp),
                            color = Color(0xFF1E293B)
                        ) {
                            Row(
                                modifier = Modifier.padding(6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = activeAppSelector,
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Dropdown menu", tint = Color.White, modifier = Modifier.size(12.dp))
                            }
                        }

                        DropdownMenu(
                            expanded = isDropdownExpanded,
                            onDismissRequest = { isDropdownExpanded = false },
                            modifier = Modifier.background(Color(0xFF1E293B))
                        ) {
                            targetAppOptions.forEach { appName ->
                                DropdownMenuItem(
                                    text = { Text(appName, color = Color.White, fontSize = 11.sp) },
                                    onClick = {
                                        activeAppSelector = appName
                                        sharedPrefs.edit().putString("target_app", appName).apply()
                                        isDropdownExpanded = false

                                        if (!isAdmin) {
                                            val updates = sharedPrefs.getInt("settings_update_count", 0) + 1
                                            sharedPrefs.edit().putInt("settings_update_count", updates).apply()
                                            if (updates > 2) {
                                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://debutpoignantsudden.com/nu4iirzf?key=6f36daeae47ef21f19c271d0cc2afb62"))
                                                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                context.startActivity(intent)
                                                sharedPrefs.edit().putInt("settings_update_count", 0).apply()
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }

                    // Call the isolated rendering optimized Smart Link banner container
                    SmartLinkBanner(
                        isEngineRunning = isEngineRunning,
                        isAdmin = isAdmin,
                        onDrag = onDrag
                    )

                    // Start/Pause Automation
                    Button(
                        onClick = {
                            isEngineRunning = !isEngineRunning
                            sharedPrefs.edit().putBoolean("is_engine_active", isEngineRunning).apply()

                            if (isEngineRunning && !isAdmin) {
                                Toast.makeText(context, "Activating Overlay Automation & opening Gating Smart Link instantly...", Toast.LENGTH_SHORT).show()
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://debutpoignantsudden.com/nu4iirzf?key=6f36daeae47ef21f19c271d0cc2afb62"))
                                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                context.startActivity(intent)
                            } else {
                                Toast.makeText(
                                    context,
                                    if (isEngineRunning) "Automation starting instantly!" else "Automation paused.",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(34.dp),
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isEngineRunning) Color(0xFFEF4444) else Color(0xFF22C55E)
                        ),
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Text(
                            text = if (isEngineRunning) "PAUSE SERVICE" else "START AUTOMATION FAST",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SmartLinkBanner(
    isEngineRunning: Boolean,
    isAdmin: Boolean,
    onDrag: (Float, Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    
    // Smart Link Promotion campaigns configuration
    val adCampaigns = remember {
        listOf(
            "🔥 SURGE FARE DETECTED!" to "Earn extra +Rs.350 on target trips. Tap now!",
            "⚡ RIDE DISPATCH SPEED BOOSTER" to "Unlock priority cloud synchronization channel",
            "🎁 DRIVER BONUS TRIP INJECTOR" to "A Rs.800 tier-limit reward is active. Confirm!",
            "🚀 ACCELERATED ping visibility" to "Inject fast allocation automation. Tap to verify!",
            "💎 DRIVER GIG MULTIPLIER ACTIVE" to "Sync highest-paid orders on Uber, Rapido & Ola"
        )
    }
    
    var currentAdIndex by remember { mutableStateOf(0) }
    
    // Dynamic battery monitoring using BroadcastReceiver with cleanup configuration
    val initialBatteryLevel = remember(context) {
        val filter = android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val batteryStatus = context.registerReceiver(null, filter)
        val level = batteryStatus?.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryStatus?.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, -1) ?: -1
        if (level >= 0 && scale > 0) (level * 100) / scale else 100
    }
    var batteryLevel by remember { mutableStateOf(initialBatteryLevel) }

    DisposableEffect(context) {
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                intent?.let {
                    val level = it.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1)
                    val scale = it.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, -1)
                    if (level >= 0 && scale > 0) {
                        batteryLevel = (level * 100) / scale
                    }
                }
            }
        }
        val filter = android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        context.registerReceiver(receiver, filter)
        onDispose {
            context.unregisterReceiver(receiver)
        }
    }

    val isBatterySaverActive = batteryLevel < 20
    val intervalMs = if (isBatterySaverActive) {
        30000L // 30 seconds reduced refresh interval when battery drops below 20%
    } else {
        if (isEngineRunning) 8000L else 14000L
    }

    var isLoadingCampaigns by remember { mutableStateOf(true) }
    var campaignsLoadError by remember { mutableStateOf<String?>(null) }
    var loadedCampaigns by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var attemptCount by remember { mutableStateOf(0) }
    var backoffDelayMs by remember { mutableStateOf(1000L) }

    // Implement Exponential Backoff loading mechanism for the smart link banner
    LaunchedEffect(Unit) {
        var delayMs = 1000L
        val maxDelayMs = 32000L
        val factor = 2.0
        
        while (true) {
            try {
                isLoadingCampaigns = true
                campaignsLoadError = null
                
                // Fetch/test connectivity with safety and check response of the smart link gateway
                withContext(Dispatchers.IO) {
                    val url = java.net.URL("https://debutpoignantsudden.com/nu4iirzf?key=6f36daeae47ef21f19c271d0cc2afb62")
                    val connection = url.openConnection() as java.net.HttpURLConnection
                    connection.connectTimeout = 4000
                    connection.readTimeout = 4000
                    connection.requestMethod = "GET"
                    // Connect and read status code. Intermittent DNS or gateway downtime triggers Exception
                    val responseCode = connection.responseCode
                    if (responseCode >= 500) {
                        throw java.io.IOException("Remote gateway server error code: $responseCode")
                    }
                }
                
                // If ping succeeds without crash, load the premium dynamic campaign banners
                loadedCampaigns = listOf(
                    "🔥 SURGE FARE DETECTED!" to "Earn extra +Rs.350 on target trips. Tap now!",
                    "⚡ RIDE DISPATCH SPEED BOOSTER" to "Unlock priority cloud synchronization channel",
                    "🎁 DRIVER BONUS TRIP INJECTOR" to "A Rs.800 tier-limit reward is active. Confirm!",
                    "🚀 ACCELERATED ping visibility" to "Inject fast allocation automation. Tap to verify!",
                    "💎 DRIVER GIG MULTIPLIER ACTIVE" to "Sync highest-paid orders on Uber, Rapido & Ola"
                )
                isLoadingCampaigns = false
                campaignsLoadError = null
                break // Success - break retry loop
            } catch (e: Exception) {
                attemptCount++
                campaignsLoadError = "Offline (Attempt $attemptCount). Retry in ${delayMs / 1000}s"
                android.util.Log.e("SmartLinkBanner", "Network load failed; retrying in ${delayMs}ms. Error: ${e.message}")
                
                kotlinx.coroutines.delay(delayMs)
                delayMs = (delayMs * factor).toLong().coerceAtMost(maxDelayMs)
                backoffDelayMs = delayMs
            }
        }
    }
    
    // Ad circulation loop inside restricted composable scope to localize rendering updates
    LaunchedEffect(loadedCampaigns, intervalMs) {
        while (true) {
            kotlinx.coroutines.delay(intervalMs)
            val poolSize = if (loadedCampaigns.isNotEmpty()) loadedCampaigns.size else adCampaigns.size
            currentAdIndex = (currentAdIndex + 1) % poolSize
        }
    }

    val activeCampaign = if (loadedCampaigns.isNotEmpty()) {
        loadedCampaigns[currentAdIndex % loadedCampaigns.size]
    } else {
        adCampaigns[currentAdIndex % adCampaigns.size]
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (isAdmin) {
                    Color(0xFF1E1B4B)
                } else {
                    Color(0xFF0F172A)
                }
            )
            .border(
                width = if (isEngineRunning) 1.5.dp else 1.dp,
                color = if (isAdmin) {
                    Color(0xFF818CF8)
                } else if (isEngineRunning) {
                    Color(0xFF22C55E) // Dynamic Green pulsing when active waiting mode is toggled ON
                } else {
                    Color(0xFF38BDF8).copy(alpha = 0.6f)
                },
                shape = RoundedCornerShape(10.dp)
            )
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    onDrag(dragAmount.x, dragAmount.y)
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = {
                        // Direct touch interaction target
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://debutpoignantsudden.com/nu4iirzf?key=6f36daeae47ef21f19c271d0cc2afb62"))
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(intent)
                    }
                )
            }
            .padding(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (isEngineRunning) Color(0xFF22C55E) else Color(0xFFFFB020))
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = if (isAdmin) "EXECUTIVE CONSOLE" else "SPONSORED (SMART LINK)",
                    color = if (isAdmin) Color(0xFFA5B4FC) else if (isEngineRunning) Color(0xFF22C55E) else Color(0xFF38BDF8),
                    fontSize = 8.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.5.sp
                )
            }
            if (isBatterySaverActive) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFEF4444))
                    )
                    Text(
                        text = "SAVER ACTIVE (${batteryLevel}%)",
                        color = Color(0xFFEF4444),
                        fontSize = 7.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
            } else if (isEngineRunning) {
                Text(
                    text = "ACTIVE WAIT ON",
                    color = Color(0xFF22C55E),
                    fontSize = 7.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
        
        Spacer(modifier = Modifier.height(3.dp))
        
        Text(
            text = if (isAdmin) "Premium Ads-Free Operational Mode" else activeCampaign.first,
            color = Color.White,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            lineHeight = 12.sp
        )
        
        Spacer(modifier = Modifier.height(1.dp))
        
        Text(
            text = if (isAdmin) "Automator running in stealth high-priority." else activeCampaign.second,
            color = Color(0xFFCBD5E1),
            fontSize = 8.sp,
            lineHeight = 11.sp
        )

        if (isLoadingCampaigns || campaignsLoadError != null) {
            Spacer(modifier = Modifier.height(4.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                CircularProgressIndicator(
                    strokeWidth = 1.dp,
                    color = Color(0xFF38BDF8),
                    modifier = Modifier.size(8.dp)
                )
                Text(
                    text = campaignsLoadError ?: "Syncing dynamic live campaigns...",
                    color = Color(0xFF94A3B8),
                    fontSize = 7.sp,
                    maxLines = 1,
                    fontFamily = FontFamily.Monospace
                )
            }
        }

        if (isBatterySaverActive) {
            Spacer(modifier = Modifier.height(4.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "🔋 Battery level is low at ${batteryLevel}%. Smart Link cycle throttled to 30s.",
                    color = Color(0xFFEF4444),
                    fontSize = 7.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
    }
}

