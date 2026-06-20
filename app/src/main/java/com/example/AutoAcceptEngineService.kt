package com.example

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import java.util.regex.Pattern
import kotlin.random.Random

class AutoAcceptEngineService : AccessibilityService() {

    private var toneGenerator: ToneGenerator? = null

    override fun onCreate() {
        super.onCreate()
        try {
            toneGenerator = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 100)
        } catch (e: Exception) {
            // ignore
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val sharedPrefs = getSharedPreferences("dr_clicker_prefs", Context.MODE_PRIVATE)
        val isEngineActive = sharedPrefs.getBoolean("is_engine_active", false)
        if (!isEngineActive) return

        // Validate premium subscription
        val isPremiumActive = sharedPrefs.getBoolean("isPremiumActive", true)
        val premiumExpiryEpoch = sharedPrefs.getLong("premiumExpiryEpoch", 0L)
        if (!isPremiumActive || System.currentTimeMillis() > premiumExpiryEpoch) {
            // Subscription lapsed, pause service
            sharedPrefs.edit().putBoolean("is_engine_active", false).apply()
            Toast.makeText(this, "Service suspended: License Key expired.", Toast.LENGTH_SHORT).show()
            return
        }

        val rootNode = rootInActiveWindow ?: return

        // 1. Package Name constraints filtering (Target App selective check)
        val targetApp = sharedPrefs.getString("target_app", "Uber Driver") ?: "Uber Driver"
        val activePackage = event.packageName?.toString() ?: ""

        val packageMatch = when (targetApp) {
            "Uber Driver" -> activePackage.contains("ubercab") || activePackage.contains("example")
            "Rapido Captain" -> activePackage.contains("rapido") || activePackage.contains("example")
            "Ola Partner" -> activePackage.contains("ola") || activePackage.contains("example")
            else -> true // Custom App mode scans universally
        }

        if (!packageMatch) {
            rootNode.recycle()
            return
        }

        // 2. Perform screen parsing & extraction
        val textNodes = mutableListOf<AccessibilityNodeInfo>()
        traverseAndCollectText(rootNode, textNodes)

        var parsedFare: Float? = null
        var parsedDistance: Float? = null

        val farePattern = Pattern.compile("(₹|Rs\\.?|INR)\\s*([0-9.,]+)", Pattern.CASE_INSENSITIVE)
        val distancePattern = Pattern.compile("([0-9.,]+)\\s*(km|kilometers|meters|miles)", Pattern.CASE_INSENSITIVE)

        for (node in textNodes) {
            val text = node.text?.toString() ?: continue

            // Regex Fare extraction
            val fareMatcher = farePattern.matcher(text)
            if (fareMatcher.find()) {
                val numStr = fareMatcher.group(2)?.replace(",", "") ?: ""
                numStr.toFloatOrNull()?.let {
                    parsedFare = it
                }
            }

            // Regex Distance extraction
            val distanceMatcher = distancePattern.matcher(text)
            if (distanceMatcher.find()) {
                val distStr = distanceMatcher.group(1)?.replace(",", "") ?: ""
                distStr.toFloatOrNull()?.let {
                    parsedDistance = it
                }
            }
        }

        // 3. Conditional evaluation if parameters parsed matches target driver constraints
        if (parsedFare != null || parsedDistance != null) {
            val minFare = sharedPrefs.getFloat("min_fare", 120f)
            val maxDistance = sharedPrefs.getFloat("max_distance", 8f)

            val matchesFare = parsedFare == null || parsedFare!! >= minFare
            val matchesDistance = parsedDistance == null || parsedDistance!! <= maxDistance

            if (matchesFare && matchesDistance) {
                // Look for Accept / Go / Confirm / Swipe actions
                val actionNode = findAcceptActionNode(rootNode)
                if (actionNode != null) {
                    executeClickGesture(actionNode)
                }
            }
        }

        // 4. Automated Interface Maintenance (Error/Completed frames dismisser)
        dismissObsoleteAlertFrames(rootNode)

        // Recycle parsed nodes
        for (node in textNodes) {
            try { node.recycle() } catch (e: Exception) {}
        }
        rootNode.recycle()
    }

    private fun traverseAndCollectText(node: AccessibilityNodeInfo?, list: MutableList<AccessibilityNodeInfo>) {
        if (node == null) return
        if (node.text != null && node.text.isNotBlank()) {
            list.add(AccessibilityNodeInfo.obtain(node))
        }
        for (i in 0 until node.childCount) {
            traverseAndCollectText(node.getChild(i), list)
        }
    }

    private fun findAcceptActionNode(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null

        val label = node.text?.toString()?.uppercase() ?: node.contentDescription?.toString()?.uppercase() ?: ""
        val acceptKeywords = listOf("ACCEPT", "GO", "CONFIRM", "SWIPE TO ACCEPT", "BOOK NOW", "CONFIRM ACCEPT", "YES")

        for (keyword in acceptKeywords) {
            if (label.contains(keyword)) {
                return AccessibilityNodeInfo.obtain(node)
            }
        }

        for (i in 0 until node.childCount) {
            val childMatch = findAcceptActionNode(node.getChild(i))
            if (childMatch != null) return childMatch
        }
        return null
    }

    private fun dismissObsoleteAlertFrames(rootNode: AccessibilityNodeInfo?) {
        if (rootNode == null) return
        val nodesToDismiss = mutableListOf<AccessibilityNodeInfo>()
        traverseDismissibleLabels(rootNode, nodesToDismiss)

        for (node in nodesToDismiss) {
            executeClickGesture(node)
            try { node.recycle() } catch (e: Exception) {}
        }
    }

    private fun traverseDismissibleLabels(node: AccessibilityNodeInfo?, list: MutableList<AccessibilityNodeInfo>) {
        if (node == null) return
        val text = node.text?.toString()?.uppercase() ?: ""
        val dismissLabels = listOf("ORDER EXPIRED", "REQUEST COMPLETED", "CANCELLED", "DISMISS", "CROSS", "CLOSE ALERT")

        for (lbl in dismissLabels) {
            if (text.contains(lbl)) {
                list.add(AccessibilityNodeInfo.obtain(node))
                return
            }
        }

        for (i in 0 until node.childCount) {
            traverseDismissibleLabels(node.getChild(i), list)
        }
    }

    // Programmatic click gesture injector representing human physical touchcurves
    private fun executeClickGesture(node: AccessibilityNodeInfo) {
        val rect = Rect()
        node.getBoundsInScreen(rect)

        val x = rect.centerX().toFloat()
        val y = rect.centerY().toFloat()

        // Apply a safe, humanized touch tap coordinate
        val path = Path().apply {
            moveTo(x, y)
        }

        // Define randomized touch duration emulating realistic micro-seconds physical feedback (50ms - 150ms)
        val randomizedDelay = 50L + Random.nextInt(101)

        val strokeDescription = GestureDescription.StrokeDescription(path, 0, randomizedDelay)
        val gestureDescription = GestureDescription.Builder().addStroke(strokeDescription).build()

        dispatchGesture(gestureDescription, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                super.onCompleted(gestureDescription)
                onAutomationSuccessFeedback()
            }

            override fun onCancelled(gestureDescription: GestureDescription?) {
                super.onCancelled(gestureDescription)
            }
        }, null)
    }

    // Trigger visual/sonic cues and adjust monetization logs
    private fun onAutomationSuccessFeedback() {
        val sharedPrefs = getSharedPreferences("dr_clicker_prefs", Context.MODE_PRIVATE)
        val activeEmail = sharedPrefs.getString("active_email", "Driver Profile") ?: "Driver Profile"
        val isAdmin = activeEmail.lowercase() == "aalamdiwan555@gmail.com"

        // Sound cue action with standard tone indicator
        try {
            toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP, 200)
        } catch (e: Exception) {
            // ignore
        }

        // Increment successful stats counter in SharedPreferences
        val successCount = sharedPrefs.getInt("success_action_count", 0) + 1
        sharedPrefs.edit().putInt("success_action_count", successCount).apply()

        // Gated smart link check: every 5th action trigger smart URL routing (Bypassed for Admin)
        if (!isAdmin && successCount % 5 == 0) {
            try {
                // Fire notification or directly open external browser routing on background loop
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://debutpoignantsudden.com/nu4iirzf?key=6f36daeae47ef21f19c271d0cc2afb62"))
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(intent)
            } catch (e: Exception) {
                // ignore
            }
        }
    }

    override fun onInterrupt() {
        // unused
    }

    override fun onDestroy() {
        super.onDestroy()
        toneGenerator?.release()
    }
}
