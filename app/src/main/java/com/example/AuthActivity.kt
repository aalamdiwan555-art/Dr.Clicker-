package com.example

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.util.Patterns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.MainActivity
import com.example.R
import com.example.ui.theme.MyApplicationTheme
import com.airbnb.lottie.compose.*
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInClient
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.DatabaseReference

class AuthActivity : ComponentActivity() {

    private lateinit var auth: FirebaseAuth
    private lateinit var database: DatabaseReference
    private lateinit var googleSignInClient: GoogleSignInClient
    private lateinit var hardwareId: String

    // Reactive Compose states
    private val isFirebaseLoading = mutableStateOf(false)
    private val securityWarningMessage = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // 1. Programmatic Firebase config initialization
        initializeFirebase()

        // 2. Setup Google Sign-In options
        setupGoogleSignIn()

        hardwareId = Settings.Secure.getString(contentResolver, Settings.Secure.ANDROID_ID) ?: "unknown_hardware_token"

        // 3. Cached auto-relogin check
        if (auth.currentUser != null) {
            verifyDeviceHardwareLock()
        }

        // 4. Render main view via Compose
        setContent {
            MyApplicationTheme {
                AuthScreen()
            }
        }
    }

    private fun initializeFirebase() {
        try {
            if (FirebaseApp.getApps(this).isEmpty()) {
                val options = FirebaseOptions.Builder()
                    .setProjectId("dr-clicker")
                    .setApplicationId("1:25271718078:web:297f68fbab76aedb824eef")
                    .setApiKey("AIzaSyDGiFx0EuvxOzrlc0jW__G_qs_Xg8Z64sQ")
                    .setDatabaseUrl("https://dr-clicker-default-rtdb.firebaseio.com/")
                    .build()
                FirebaseApp.initializeApp(this, options)
            }
            auth = FirebaseAuth.getInstance()
            database = FirebaseDatabase.getInstance().reference
        } catch (e: Exception) {
            Toast.makeText(this, "Firebase Setup Failed: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun setupGoogleSignIn() {
        val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestIdToken("25271718078-g6oaej134u69m2g3b5gscrc8ep6qep4o.apps.googleusercontent.com")
            .requestEmail()
            .build()
        googleSignInClient = GoogleSignIn.getClient(this, gso)
    }

    // Google SignIn Launcher Callback
    private val googleSignInLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            val task = GoogleSignIn.getSignedInAccountFromIntent(result.data)
            try {
                val account = task.getResult(ApiException::class.java)
                val idToken = account?.idToken
                if (idToken != null) {
                    val credential = GoogleAuthProvider.getCredential(idToken, null)
                    isFirebaseLoading.value = true
                    auth.signInWithCredential(credential).addOnCompleteListener { authTask ->
                        if (authTask.isSuccessful) {
                            verifyDeviceHardwareLock()
                        } else {
                            isFirebaseLoading.value = false
                            showError("Google authentication transaction rejected: " + authTask.exception?.message)
                        }
                    }
                } else {
                    showError("Google core returned null ID Token credentials signature.")
                }
            } catch (e: Exception) {
                showError("Google services API exception trace: " + e.message)
            }
        }
    }

    fun initiateGoogleOAuthFlow() {
        val signInIntent = googleSignInClient.signInIntent
        googleSignInLauncher.launch(signInIntent)
    }

    fun triggerPasswordResetEmail(email: String) {
        isFirebaseLoading.value = true
        auth.sendPasswordResetEmail(email).addOnCompleteListener { task ->
            isFirebaseLoading.value = false
            if (task.isSuccessful) {
                Toast.makeText(this, "A secure recovery link has been dispatched to $email", Toast.LENGTH_LONG).show()
            } else {
                showError("Password recovery dispatch failure: " + task.exception?.message)
            }
        }
    }

    fun verifyDeviceHardwareLock() {
        val currentUser = auth.currentUser
        if (currentUser == null) {
            isFirebaseLoading.value = false
            return
        }

        val userId = currentUser.uid
        isFirebaseLoading.value = true

        database.child("users").child(userId).get().addOnCompleteListener { task ->
            if (task.isSuccessful) {
                val snapshot = task.result
                if (snapshot == null || !snapshot.exists()) {
                    val cleanEmail = currentUser.email?.lowercase()?.trim() ?: ""
                    val userMap = mapOf(
                        "device_id" to hardwareId,
                        "isPremiumActive" to true,
                        "premiumExpiryEpoch" to (System.currentTimeMillis() + 30L * 24 * 60 * 60 * 1000), // 30 Days default premium
                        "email" to cleanEmail
                    )
                    database.child("users").child(userId).setValue(userMap).addOnCompleteListener { writeTask ->
                        isFirebaseLoading.value = false
                        if (writeTask.isSuccessful) {
                            val sharedPrefs = getSharedPreferences("dr_clicker_prefs", Context.MODE_PRIVATE)
                            sharedPrefs.edit()
                                .putString("active_email", cleanEmail)
                                .putBoolean("isPremiumActive", true)
                                .putLong("premiumExpiryEpoch", System.currentTimeMillis() + 30L * 24 * 60 * 60 * 1000)
                                .apply()

                            proceedToMain(cleanEmail)
                        } else {
                            showError("Failed to initiate cloud profile identity.")
                        }
                    }
                } else {
                    val storedDeviceId = snapshot.child("device_id").getValue(String::class.java)
                    val isPremiumActive = snapshot.child("isPremiumActive").getValue(Boolean::class.java) ?: true
                    val premiumExpiryEpoch = snapshot.child("premiumExpiryEpoch").getValue(Long::class.java) ?: (System.currentTimeMillis() + 30L * 24 * 60 * 60 * 1000)
                    val cleanEmail = currentUser.email?.lowercase()?.trim() ?: ""

                    if (storedDeviceId == hardwareId) {
                        isFirebaseLoading.value = false
                        val sharedPrefs = getSharedPreferences("dr_clicker_prefs", Context.MODE_PRIVATE)
                        sharedPrefs.edit()
                            .putString("active_email", cleanEmail)
                            .putBoolean("isPremiumActive", isPremiumActive)
                            .putLong("premiumExpiryEpoch", premiumExpiryEpoch)
                            .apply()

                        proceedToMain(cleanEmail)
                    } else {
                        isFirebaseLoading.value = false
                        executeHardwareLockHalt(storedDeviceId ?: "another primary device")
                    }
                }
            } else {
                 isFirebaseLoading.value = false
                 showError("Database connection notice: Continuing with active session profile.")
                 
                 // Active session fallback: since user signed in successfully to Firebase, let them proceed
                 val cleanEmail = currentUser.email?.lowercase()?.trim() ?: ""
                 val sharedPrefs = getSharedPreferences("dr_clicker_prefs", Context.MODE_PRIVATE)
                 sharedPrefs.edit()
                     .putString("active_email", cleanEmail)
                     .putBoolean("isPremiumActive", true)
                     .putLong("premiumExpiryEpoch", System.currentTimeMillis() + 30L * 24 * 60 * 60 * 1000)
                     .apply()
                 proceedToMain(cleanEmail)
            }
        }
    }

    private fun executeHardwareLockHalt(boundDeviceId: String) {
        securityWarningMessage.value = "Hardware Access Prohibited!\n\nThis license key is already locked to a different device.\n\nActive Hardware ID:\n$hardwareId\n\nBound Device ID:\n$boundDeviceId"
    }

    private fun rebindDeviceAndContinue() {
        val currentUser = auth.currentUser
        if (currentUser == null) {
            showError("No authenticated session found.")
            return
        }
        val userId = currentUser.uid
        isFirebaseLoading.value = true

        val cleanEmail = currentUser.email?.lowercase()?.trim() ?: ""
        val userMap = mapOf(
            "device_id" to hardwareId,
            "isPremiumActive" to true,
            "premiumExpiryEpoch" to (System.currentTimeMillis() + 30L * 24 * 60 * 60 * 1000),
            "email" to cleanEmail
        )

        database.child("users").child(userId).setValue(userMap).addOnCompleteListener { writeTask ->
            isFirebaseLoading.value = false
            if (writeTask.isSuccessful) {
                securityWarningMessage.value = null
                val sharedPrefs = getSharedPreferences("dr_clicker_prefs", Context.MODE_PRIVATE)
                sharedPrefs.edit()
                    .putString("active_email", cleanEmail)
                    .putBoolean("isPremiumActive", true)
                    .putLong("premiumExpiryEpoch", System.currentTimeMillis() + 30L * 24 * 60 * 60 * 1000)
                    .apply()

                proceedToMain(cleanEmail)
            } else {
                showError("Re-binding failed: " + writeTask.exception?.message)
            }
        }
    }

    private fun showError(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    private fun proceedToMain(email: String) {
        val intent = Intent(this, MainActivity::class.java).apply {
            putExtra("logged_in_email", email)
        }
        startActivity(intent)
        finish()
    }

    // ----------------- COMPOSE COMPOSABLES -----------------

    @Composable
    fun AuthScreen() {
        var email by remember { mutableStateOf("") }
        var password by remember { mutableStateOf("") }
        var confirmPassword by remember { mutableStateOf("") }
        var selectedTab by remember { mutableStateOf(0) } // 0 = SIGN IN, 1 = SIGN UP

        // Inline validation states
        var emailError by remember { mutableStateOf<String?>(null) }
        var passwordError by remember { mutableStateOf<String?>(null) }
        var confirmPasswordError by remember { mutableStateOf<String?>(null) }

        var passwordVisible by remember { mutableStateOf(false) }
        var confirmPasswordVisible by remember { mutableStateOf(false) }
        var showResetDialog by remember { mutableStateOf(false) }

        val context = LocalContext.current
        val isLoading by isFirebaseLoading
        val warningMessage by securityWarningMessage

        // Transition specs for entry fade-ins
        val animateAlpha by animateFloatAsState(
            targetValue = 1f,
            animationSpec = tween(1200, easing = EaseOutCubic),
            label = "entryAlpha"
        )

        val infiniteTransition = rememberInfiniteTransition(label = "cyberAura")
        val pulseScale by infiniteTransition.animateFloat(
            initialValue = 0.92f,
            targetValue = 1.35f,
            animationSpec = infiniteRepeatable(
                animation = tween(2500, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "logoPulse"
        )
        val pulseAlpha by infiniteTransition.animateFloat(
            initialValue = 0.65f,
            targetValue = 0.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(2500, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "logoPulseAlpha"
        )
        val scanOffset by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(3200, easing = EaseInOutSine),
                repeatMode = RepeatMode.Reverse
            ),
            label = "scanlineOffset"
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF090D1A)) // Deep cyber void background
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .drawBehind {
                    // Futuristic spacegrid
                    val gridSize = 45.dp.toPx()
                    val gridColor = Color(0xFF1E293B).copy(alpha = 0.45f)
                    val strokeWidth = 1.dp.toPx()

                    var x = 0f
                    while (x < size.width) {
                        drawLine(
                            color = gridColor,
                            start = Offset(x, 0f),
                            end = Offset(x, size.height),
                            strokeWidth = strokeWidth
                        )
                        x += gridSize
                    }

                    var y = 0f
                    while (y < size.height) {
                        drawLine(
                            color = gridColor,
                            start = Offset(0f, y),
                            end = Offset(size.width, y),
                            strokeWidth = strokeWidth
                        )
                        y += gridSize
                    }
                }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp)
                    .alpha(animateAlpha),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Spacer(modifier = Modifier.height(28.dp))

                // Pulse Glowing Logo
                Box(
                    modifier = Modifier
                        .size(110.dp)
                        .testTag("logo_container"),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawCircle(
                            color = Color(0xFF38BDF8),
                            radius = (size.width / 2.1f) * pulseScale,
                            alpha = pulseAlpha,
                            style = Stroke(width = 2.dp.toPx())
                        )
                    }
                    LottieHeaderAnimation(
                        modifier = Modifier
                            .size(76.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF131B2E))
                            .border(1.5.dp, Color(0xFF38BDF8), CircleShape)
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                // App Branding Text pairing
                Text(
                    text = "DR. CLICKER",
                    color = Color.White,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 2.sp,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "Professional Logistics Auto-Assistant",
                    color = Color(0xFF38BDF8),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 1.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 4.dp)
                )

                Spacer(modifier = Modifier.height(28.dp))

                // Standard animated Tab Switcher Layout
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .clip(RoundedCornerShape(26.dp))
                        .background(Color(0xFF131B2E))
                        .border(1.dp, Color(0xFF1E293B).copy(alpha = 0.8f), RoundedCornerShape(26.dp))
                        .padding(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Sign In Tab
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(22.dp))
                            .background(if (selectedTab == 0) Color(0xFF0284C7) else Color.Transparent)
                            .clickable { selectedTab = 0 }
                            .animateContentSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "SIGN IN",
                            color = if (selectedTab == 0) Color.White else Color(0xFF94A3B8),
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 13.sp,
                            letterSpacing = 0.5.sp
                        )
                    }
                    // Sign Up Tab
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(22.dp))
                            .background(if (selectedTab == 1) Color(0xFF0284C7) else Color.Transparent)
                            .clickable { selectedTab = 1 }
                            .animateContentSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "SIGN UP",
                            color = if (selectedTab == 1) Color.White else Color(0xFF94A3B8),
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 13.sp,
                            letterSpacing = 0.5.sp
                        )
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))

                // Core Authentication Glass Card
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(16.dp)),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A).copy(alpha = 0.85f)),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    AnimatedContent(
                        targetState = selectedTab,
                        transitionSpec = {
                            val easing = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)
                            if (targetState > initialState) {
                                (slideInHorizontally(animationSpec = tween(400, easing = easing)) { width -> width / 3 } +
                                        fadeIn(animationSpec = tween(300))) togetherWith
                                (slideOutHorizontally(animationSpec = tween(400, easing = easing)) { width -> -width / 3 } +
                                        fadeOut(animationSpec = tween(150)))
                            } else {
                                (slideInHorizontally(animationSpec = tween(400, easing = easing)) { width -> -width / 3 } +
                                        fadeIn(animationSpec = tween(300))) togetherWith
                                (slideOutHorizontally(animationSpec = tween(400, easing = easing)) { width -> width / 3 } +
                                        fadeOut(animationSpec = tween(150)))
                            }
                        },
                        label = "authFormSwipeTransition"
                    ) { tab ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .animateContentSize()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                if (tab == 0) {
                                    Text(
                                        text = "Authorized Profile Login",
                                        color = Color.White,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold,
                                        textAlign = TextAlign.Center
                                    )
                                    Text(
                                        text = "Identity binding will verify hardware profile matches license.",
                                        color = Color(0xFF94A3B8),
                                        fontSize = 11.sp,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(top = 4.dp)
                                    )
                                } else {
                                    Text(
                                        text = "Register Driver Terminal",
                                        color = Color.White,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold,
                                        textAlign = TextAlign.Center
                                    )
                                    Text(
                                        text = "Establish an automation clicker profile locked to this driver device.",
                                        color = Color(0xFF94A3B8),
                                        fontSize = 11.sp,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(top = 4.dp)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(20.dp))

                            // Email Field
                            OutlinedTextField(
                                value = email,
                                onValueChange = { 
                                    email = it
                                    emailError = if (it.isEmpty()) {
                                        "Email cannot be empty"
                                    } else if (!Patterns.EMAIL_ADDRESS.matcher(it).matches()) {
                                        "Please enter a valid email address"
                                    } else {
                                        null
                                    }
                                },
                                isError = emailError != null,
                                label = { Text("Email Address", color = if (emailError != null) Color(0xFFEF4444) else Color(0xFF64748B)) },
                                leadingIcon = { Icon(Icons.Default.Email, contentDescription = "Email", tint = if (emailError != null) Color(0xFFEF4444) else Color(0xFF38BDF8)) },
                                singleLine = true,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = if (emailError != null) Color(0xFFEF4444) else Color(0xFF0284C7),
                                    unfocusedBorderColor = if (emailError != null) Color(0xFFEF4444).copy(alpha = 0.5f) else Color(0xFF1E293B),
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White,
                                    errorBorderColor = Color(0xFFEF4444),
                                    errorLabelColor = Color(0xFFEF4444)
                                ),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("email_input"),
                                shape = RoundedCornerShape(12.dp)
                            )
                            if (emailError != null) {
                                Text(
                                    text = emailError ?: "",
                                    color = Color(0xFFEF4444),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier
                                        .align(Alignment.Start)
                                        .padding(start = 6.dp, top = 4.dp)
                                )
                            }

                            Spacer(modifier = Modifier.height(14.dp))

                            // Password Field
                            OutlinedTextField(
                                value = password,
                                onValueChange = { 
                                    password = it 
                                    passwordError = if (it.isEmpty()) {
                                        "Password cannot be empty"
                                    } else if (it.length < 6) {
                                        "Password must be at least 6 characters"
                                    } else {
                                        null
                                    }
                                    if (tab == 1 && confirmPassword.isNotEmpty()) {
                                        confirmPasswordError = if (it != confirmPassword) {
                                            "Passwords do not match"
                                        } else {
                                            null
                                        }
                                    }
                                },
                                isError = passwordError != null,
                                label = { Text("Access Password", color = if (passwordError != null) Color(0xFFEF4444) else Color(0xFF64748B)) },
                                leadingIcon = { Icon(Icons.Default.Lock, contentDescription = "Lock", tint = if (passwordError != null) Color(0xFFEF4444) else Color(0xFF38BDF8)) },
                                trailingIcon = {
                                    Text(
                                        text = if (passwordVisible) "HIDE" else "SHOW",
                                        color = if (passwordError != null) Color(0xFFEF4444) else Color(0xFF38BDF8),
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 11.sp,
                                        modifier = Modifier
                                            .clickable { passwordVisible = !passwordVisible }
                                            .padding(end = 8.dp)
                                    )
                                },
                                singleLine = true,
                                visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = if (passwordError != null) Color(0xFFEF4444) else Color(0xFF0284C7),
                                    unfocusedBorderColor = if (passwordError != null) Color(0xFFEF4444).copy(alpha = 0.5f) else Color(0xFF1E293B),
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White,
                                    errorBorderColor = Color(0xFFEF4444),
                                    errorLabelColor = Color(0xFFEF4444)
                                ),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("password_input"),
                                shape = RoundedCornerShape(12.dp)
                            )
                            if (passwordError != null) {
                                Text(
                                    text = passwordError ?: "",
                                    color = Color(0xFFEF4444),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier
                                        .align(Alignment.Start)
                                        .padding(start = 6.dp, top = 4.dp)
                                )
                            }

                            // Confirm Password (Only shown on signup tab)
                            if (tab == 1) {
                                Spacer(modifier = Modifier.height(14.dp))
                                OutlinedTextField(
                                    value = confirmPassword,
                                    onValueChange = { 
                                        confirmPassword = it
                                        confirmPasswordError = if (it.isEmpty()) {
                                            "Confirm password cannot be empty"
                                        } else if (it != password) {
                                            "Passwords do not match"
                                        } else {
                                            null
                                        }
                                    },
                                    isError = confirmPasswordError != null,
                                    label = { Text("Confirm Password", color = if (confirmPasswordError != null) Color(0xFFEF4444) else Color(0xFF64748B)) },
                                    leadingIcon = { Icon(Icons.Default.CheckCircle, contentDescription = "Verify Lock", tint = if (confirmPasswordError != null) Color(0xFFEF4444) else Color(0xFF38BDF8)) },
                                    trailingIcon = {
                                        Text(
                                            text = if (confirmPasswordVisible) "HIDE" else "SHOW",
                                            color = if (confirmPasswordError != null) Color(0xFFEF4444) else Color(0xFF38BDF8),
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 11.sp,
                                            modifier = Modifier
                                                .clickable { confirmPasswordVisible = !confirmPasswordVisible }
                                                .padding(end = 8.dp)
                                        )
                                    },
                                    singleLine = true,
                                    visualTransformation = if (confirmPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = if (confirmPasswordError != null) Color(0xFFEF4444) else Color(0xFF0284C7),
                                        unfocusedBorderColor = if (confirmPasswordError != null) Color(0xFFEF4444).copy(alpha = 0.5f) else Color(0xFF1E293B),
                                        focusedTextColor = Color.White,
                                        unfocusedTextColor = Color.White,
                                        errorBorderColor = Color(0xFFEF4444),
                                        errorLabelColor = Color(0xFFEF4444)
                                    ),
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("confirm_password_input"),
                                    shape = RoundedCornerShape(12.dp)
                                )
                                if (confirmPasswordError != null) {
                                    Text(
                                        text = confirmPasswordError ?: "",
                                        color = Color(0xFFEF4444),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier
                                            .align(Alignment.Start)
                                            .padding(start = 6.dp, top = 4.dp)
                                    )
                                }
                            }

                            // Forgot Password Link Trigger (only shown in Login Mode)
                            if (tab == 0) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 12.dp),
                                    contentAlignment = Alignment.CenterEnd
                                ) {
                                    Text(
                                        text = "Forgot Access Key?",
                                        color = Color(0xFF38BDF8),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier
                                            .clickable { showResetDialog = true }
                                            .testTag("forgot_password_button")
                                    )
                                }
                            }

                            if (tab == 1) {
                                Spacer(modifier = Modifier.height(18.dp))
                            }

                            // Primary Action Button
                            Button(
                                onClick = {
                                    if (tab == 0) {
                                        // Validate and Sign In
                                        val isEmailValid = email.isNotEmpty() && Patterns.EMAIL_ADDRESS.matcher(email).matches()
                                        val isPasswordValid = password.length >= 6
                                        
                                        emailError = if (!isEmailValid) "Please enter a valid email profile address" else null
                                        passwordError = if (!isPasswordValid) "Password must have at least 6 characters" else null

                                        if (!isEmailValid || !isPasswordValid) {
                                            return@Button
                                        }
                                        isFirebaseLoading.value = true
                                        auth.signInWithEmailAndPassword(email, password).addOnCompleteListener { task ->
                                            if (task.isSuccessful) {
                                                verifyDeviceHardwareLock()
                                            } else {
                                                isFirebaseLoading.value = false
                                                showError("Authentication signature mismatch: " + task.exception?.message)
                                            }
                                        }
                                    } else {
                                        // Validate and Sign Up
                                        val isEmailValid = email.isNotEmpty() && Patterns.EMAIL_ADDRESS.matcher(email).matches()
                                        val isPasswordValid = password.length >= 6
                                        val isConfirmPasswordValid = confirmPassword == password

                                        emailError = if (!isEmailValid) "Please enter a valid email profile address" else null
                                        passwordError = if (!isPasswordValid) "Password must have at least 6 characters" else null
                                        confirmPasswordError = if (!isConfirmPasswordValid) "Confirmation password configuration mismatch!" else null

                                        if (!isEmailValid || !isPasswordValid || !isConfirmPasswordValid) {
                                            return@Button
                                        }
                                        isFirebaseLoading.value = true
                                        auth.createUserWithEmailAndPassword(email, password).addOnCompleteListener { task ->
                                            if (task.isSuccessful) {
                                                verifyDeviceHardwareLock()
                                            } else {
                                                isFirebaseLoading.value = false
                                                showError("Failed to register credential profile: " + task.exception?.message)
                                            }
                                        }
                                    }
                                },
                                enabled = !isLoading,
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7)),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("submit_button")
                            ) {
                                if (isLoading) {
                                    CircularProgressIndicator(color = Color.White, modifier = Modifier.size(24.dp))
                                } else {
                                    Text(
                                        text = if (tab == 0) "SECURE PROFILE LOGIN" else "REGISTER HARDWARE KEY",
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 14.sp,
                                        letterSpacing = 1.sp
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(14.dp))

                            // Google SSO Button Option
                            OutlinedButton(
                                onClick = { initiateGoogleOAuthFlow() },
                                enabled = !isLoading,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, Color(0xFF1E293B)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("google_sso_button")
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Lock,
                                        contentDescription = "Google Icon",
                                        tint = Color(0xFF38BDF8),
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "Continue via Google Gateway",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))

                // Interactive Futuristic Hardware signature Terminal panel
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF020617))
                        .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(12.dp))
                        .padding(14.dp)
                ) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = "Terminal Icon",
                                tint = Color(0xFF38BDF8),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "LICENSED PROTOCOL SIGNATURE TERMINAL",
                                color = Color(0xFF38BDF8),
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                letterSpacing = 1.sp
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "SECURED HARDWARE STACK ID:\n$hardwareId",
                            color = Color(0xFF10B981),
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            lineHeight = 15.sp
                        )
                    }

                    // Futuristic hologram scroll-scanning bar overlay
                    Canvas(modifier = Modifier.matchParentSize()) {
                        val lineY = size.height * scanOffset
                        drawLine(
                            color = Color(0xFF38BDF8).copy(alpha = 0.35f),
                            start = Offset(0f, lineY),
                            end = Offset(size.width, lineY),
                            strokeWidth = 3.dp.toPx()
                        )
                    }
                }

                Spacer(modifier = Modifier.height(28.dp))
            }

            // Anti Account sharing banner warning system dialog overlay
            AnimatedVisibility(
                visible = warningMessage != null,
                enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
                exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                if (warningMessage != null) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp)
                            .border(1.5.dp, Color(0xFFEF4444), RoundedCornerShape(14.dp)),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1B1B)),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = "Alert",
                                tint = Color(0xFFEF4444),
                                modifier = Modifier.size(36.dp)
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = "HARDWARE PROFILE SIGNATURE INVALID",
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Black,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = warningMessage ?: "",
                                color = Color(0xFFFCA5A5),
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        auth.signOut()
                                        val sharedPrefs = getSharedPreferences("dr_clicker_prefs", Context.MODE_PRIVATE)
                                        sharedPrefs.edit().remove("active_email").apply()
                                        securityWarningMessage.value = null
                                    },
                                    border = BorderStroke(1.dp, Color(0xFFEF4444)),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFEF4444)),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("DISMISS & OUT", maxLines = 1, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                                Button(
                                    onClick = { rebindDeviceAndContinue() },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981)),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.weight(1.2f)
                                ) {
                                    Text("TRANSFER LICENSE", maxLines = 1, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }

             // Beautiful custom Dialog modal helper for recovery with rich user feedback
             if (showResetDialog) {
                 var resetEmail by remember { mutableStateOf("") }
                 var resetEmailError by remember { mutableStateOf<String?>(null) }
                 var isResetLoading by remember { mutableStateOf(false) }
                 var resetSuccessMsg by remember { mutableStateOf<String?>(null) }
                 var resetErrorMsg by remember { mutableStateOf<String?>(null) }
 
                 Dialog(onDismissRequest = { if (!isResetLoading) showResetDialog = false }) {
                     Card(
                         modifier = Modifier
                             .fillMaxWidth()
                             .padding(16.dp)
                             .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(16.dp)),
                         colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A)),
                         shape = RoundedCornerShape(16.dp)
                     ) {
                         Column(
                             modifier = Modifier.padding(20.dp),
                             horizontalAlignment = Alignment.CenterHorizontally
                         ) {
                             Icon(
                                 imageVector = if (resetSuccessMsg != null) Icons.Default.CheckCircle else Icons.Default.Refresh,
                                 contentDescription = "Lock Restore",
                                 tint = if (resetSuccessMsg != null) Color(0xFF10B981) else Color(0xFF38BDF8),
                                 modifier = Modifier.size(40.dp)
                             )
                             Spacer(modifier = Modifier.height(12.dp))
                             Text(
                                 text = if (resetSuccessMsg != null) "DISPATCH SUCCESSFUL" else "RECOVERY DISPATCH",
                                 color = Color.White,
                                 fontSize = 16.sp,
                                 fontWeight = FontWeight.ExtraBold,
                                 letterSpacing = 0.5.sp
                             )
                             Text(
                                 text = resetSuccessMsg ?: "Specify your registered profile email. An automated password recovery link will be sent to restore access.",
                                 color = if (resetSuccessMsg != null) Color(0xFF4ADE80) else Color(0xFF94A3B8),
                                 fontSize = 11.sp,
                                 textAlign = TextAlign.Center,
                                 modifier = Modifier.padding(vertical = 10.dp)
                             )
 
                             if (resetSuccessMsg == null) {
                                 OutlinedTextField(
                                     value = resetEmail,
                                     onValueChange = { 
                                         resetEmail = it
                                         resetEmailError = if (it.isEmpty()) {
                                             "Email cannot be empty"
                                         } else if (!Patterns.EMAIL_ADDRESS.matcher(it).matches()) {
                                             "Please enter a valid email address"
                                         } else {
                                             null
                                         }
                                     },
                                     isError = resetEmailError != null,
                                     label = { Text("Email Profile Address", color = if (resetEmailError != null) Color(0xFFEF4444) else Color(0xFF64748B)) },
                                     singleLine = true,
                                     colors = OutlinedTextFieldDefaults.colors(
                                         focusedBorderColor = if (resetEmailError != null) Color(0xFFEF4444) else Color(0xFF0284C7),
                                         unfocusedBorderColor = if (resetEmailError != null) Color(0xFFEF4444).copy(alpha = 0.5f) else Color(0xFF1E293B),
                                         focusedTextColor = Color.White,
                                         unfocusedTextColor = Color.White
                                     ),
                                     modifier = Modifier
                                         .fillMaxWidth()
                                         .testTag("reset_email_input"),
                                     shape = RoundedCornerShape(12.dp)
                                 )
 
                                 if (resetEmailError != null) {
                                     Text(
                                         text = resetEmailError ?: "",
                                         color = Color(0xFFEF4444),
                                         fontSize = 11.sp,
                                         fontWeight = FontWeight.Medium,
                                         modifier = Modifier
                                             .align(Alignment.Start)
                                             .padding(start = 6.dp, top = 4.dp)
                                     )
                                 }
 
                                 if (resetErrorMsg != null) {
                                     Spacer(modifier = Modifier.height(8.dp))
                                     Text(
                                         text = resetErrorMsg ?: "",
                                         color = Color(0xFFF87171),
                                         fontSize = 11.sp,
                                         fontWeight = FontWeight.SemiBold,
                                         modifier = Modifier.align(Alignment.Start)
                                     )
                                 }
                             }
 
                             Spacer(modifier = Modifier.height(18.dp))
 
                             Row(
                                 modifier = Modifier.fillMaxWidth(),
                                 horizontalArrangement = Arrangement.spacedBy(10.dp)
                             ) {
                                 if (resetSuccessMsg != null) {
                                     Button(
                                         onClick = { showResetDialog = false },
                                         modifier = Modifier.fillMaxWidth(),
                                         colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981)),
                                         shape = RoundedCornerShape(8.dp)
                                     ) {
                                         Text("DONE", fontWeight = FontWeight.Bold)
                                     }
                                 } else {
                                     OutlinedButton(
                                         onClick = { showResetDialog = false },
                                         enabled = !isResetLoading,
                                         modifier = Modifier.weight(1f),
                                         colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                                         border = BorderStroke(1.dp, Color(0xFF1E293B)),
                                         shape = RoundedCornerShape(8.dp)
                                     ) {
                                         Text("CANCEL")
                                     }
                                     Button(
                                         onClick = {
                                             val cEmail = resetEmail.trim()
                                             if (cEmail.isEmpty() || !Patterns.EMAIL_ADDRESS.matcher(cEmail).matches()) {
                                                 resetEmailError = "Please enter a valid driver email profile"
                                                 return@Button
                                             }
                                             isResetLoading = true
                                             resetErrorMsg = null
                                             auth.sendPasswordResetEmail(cEmail).addOnCompleteListener { task ->
                                                 isResetLoading = false
                                                 if (task.isSuccessful) {
                                                     resetSuccessMsg = "A secure recovery link has been dispatched to $cEmail. Please check your inbox or spam directory."
                                                 } else {
                                                     resetErrorMsg = "Dispatch failed: ${task.exception?.message}"
                                                 }
                                             }
                                         },
                                         enabled = !isResetLoading,
                                         modifier = Modifier.weight(1.5f),
                                         colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7)),
                                         shape = RoundedCornerShape(8.dp)
                                     ) {
                                         if (isResetLoading) {
                                             CircularProgressIndicator(color = Color.White, modifier = Modifier.size(18.dp))
                                         } else {
                                             Text("DISPATCH LINK", fontWeight = FontWeight.Bold)
                                         }
                                     }
                                 }
                             }
                         }
                     }
                 }
             }
        }
    }
}

@Composable
fun LottieHeaderAnimation(modifier: Modifier = Modifier) {
    val composition by rememberLottieComposition(
        spec = LottieCompositionSpec.Url("https://lottie.host/8040d7ad-2be2-4b7b-b8da-7a13daba8a44/f7u3pW6hS2.json")
    )
    
    val progress by animateLottieCompositionAsState(
        composition = composition,
        iterations = LottieConstants.IterateForever,
        restartOnPlay = true
    )

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        if (composition != null) {
            LottieAnimation(
                composition = composition,
                progress = { progress },
                modifier = Modifier.fillMaxSize().padding(2.dp)
            )
        } else {
            var isPulsing by remember { mutableStateOf(false) }
            val scale by animateFloatAsState(
                targetValue = if (isPulsing) 1.15f else 0.85f,
                animationSpec = infiniteRepeatable(
                    animation = tween(1200, easing = EaseInOutSine),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "fallbackPulse"
            )
            LaunchedEffect(Unit) {
                isPulsing = true
            }
            Image(
                painter = painterResource(id = R.drawable.ic_dr_clicker_logo),
                contentDescription = "Fallback Logo",
                modifier = Modifier
                    .fillMaxSize()
                    .scale(scale)
                    .padding(12.dp)
            )
        }
    }
}

