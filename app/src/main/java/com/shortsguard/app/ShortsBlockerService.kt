package com.shortsguard.app

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class ShortsBlockerService : AccessibilityService() {

    private var lastActionTime: Long = 0
    private val actionCooldownMs: Long = 650
    private val mainHandler = Handler(Looper.getMainLooper())

    private var windowManager: WindowManager? = null
    private var tabMaskView: View? = null
    private var isTabMaskAttached: Boolean = false
    private var lastTabMaskBounds: Rect = Rect()

    private var shieldOverlayView: LinearLayout? = null
    private var shieldTitleView: TextView? = null
    private var shieldSubtitleView: TextView? = null
    private var isShieldAttached: Boolean = false
    private val hideShieldRunnable = Runnable { removeShieldOverlay() }

    companion object {
        var isServiceRunning: Boolean = false
            private set

        private const val PKG_OUR_APP = "com.shortsguard.app"

        private val YOUTUBE_PACKAGES = setOf(
            "com.google.android.youtube",
            "app.revanced.android.youtube"
        )
        private val INSTAGRAM_PACKAGES = setOf(
            "com.instagram.android",
            "com.instagram.lite"
        )
        private val FACEBOOK_PACKAGES = setOf(
            "com.facebook.katana",
            "com.facebook.lite",
            "com.facebook.wakizashi"
        )
        private val BROWSER_PACKAGES = setOf(
            "com.android.chrome",
            "com.chrome.beta",
            "com.chrome.canary",
            "com.chrome.dev",
            "com.sec.android.app.sbrowser",
            "com.sec.android.app.sbrowser.beta",
            "com.mi.globalbrowser",
            "com.android.browser",
            "com.brave.browser",
            "com.microsoft.emmx",
            "org.mozilla.firefox",
            "org.mozilla.firefox_beta",
            "com.opera.browser",
            "com.opera.mini.native",
            "com.duckduckgo.mobile.android",
            "com.kiwibrowser.browser"
        )
        private val WHATSAPP_PACKAGES = setOf(
            "com.whatsapp",
            "com.whatsapp.w4b"
        )
        private val TIKTOK_PACKAGES = setOf(
            "com.zhiliaoapp.musically",
            "com.ss.android.ugc.trill",
            "com.zhiliaoapp.musically.go"
        )
        private const val PKG_SNAPCHAT = "com.snapchat.android"

        private val SETTINGS_PACKAGES = setOf(
            "com.android.settings",
            "com.miui.securitycenter",
            "com.google.android.packageinstaller",
            "com.android.packageinstaller",
            "com.samsung.android.packageinstaller",
            "com.miui.packageinstaller"
        )

        private val ALL_TARGET_PACKAGES = YOUTUBE_PACKAGES + INSTAGRAM_PACKAGES +
            FACEBOOK_PACKAGES + BROWSER_PACKAGES + WHATSAPP_PACKAGES +
            TIKTOK_PACKAGES + PKG_SNAPCHAT
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        isServiceRunning = true
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
    }

    override fun onDestroy() {
        super.onDestroy()
        isServiceRunning = false
        removeTabMask()
        removeShieldOverlay()
    }

    override fun onInterrupt() {
        isServiceRunning = false
        removeTabMask()
        removeShieldOverlay()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return

        val packageName = event.packageName?.toString() ?: return

        // 1. NEVER block inside ShortsGuard itself
        if (packageName == PKG_OUR_APP || packageName == applicationContext.packageName) {
            removeTabMask()
            return
        }

        // 2. Remove YouTube bottom-tab mask when outside YouTube
        if (!YOUTUBE_PACKAGES.contains(packageName)) {
            removeTabMask()
        }

        val currentTime = System.currentTimeMillis()
        if (currentTime - lastActionTime < actionCooldownMs) {
            return
        }

        // 3. Anti-Tamper Lockdown Guard: prevent disabling/uninstalling ShortsGuard while locked
        if (BlockPreferences.isLockdownActive(this) && SETTINGS_PACKAGES.contains(packageName)) {
            handleLockdownTamperCheck()
            return
        }

        // 4. Pre-emptive Click Interception inside enabled target apps
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED && ALL_TARGET_PACKAGES.contains(packageName)) {
            if (handleDirectClickEvent(packageName, event)) {
                return
            }
        }

        // 5. App-specific detection
        when {
            YOUTUBE_PACKAGES.contains(packageName) && BlockPreferences.isYoutubeBlockEnabled(this) -> {
                handleYoutubeEvent(event)
            }
            INSTAGRAM_PACKAGES.contains(packageName) && BlockPreferences.isInstagramBlockEnabled(this) -> {
                handleInstagramEvent(event)
            }
            FACEBOOK_PACKAGES.contains(packageName) && BlockPreferences.isFacebookBlockEnabled(this) -> {
                handleFacebookEvent(event)
            }
            BROWSER_PACKAGES.contains(packageName) && BlockPreferences.isChromeBlockEnabled(this) -> {
                handleBrowserEvent()
            }
            WHATSAPP_PACKAGES.contains(packageName) && BlockPreferences.isWhatsappBlockEnabled(this) -> {
                handleWhatsappEvent(event)
            }
            TIKTOK_PACKAGES.contains(packageName) && BlockPreferences.isOtherAppsBlockEnabled(this) -> {
                triggerBlockAction("TikTok")
            }
            packageName == PKG_SNAPCHAT && BlockPreferences.isOtherAppsBlockEnabled(this) -> {
                handleSnapchatEvent()
            }
        }
    }

    /**
     * Catches explicit taps on Shorts / Reels tabs or cards before the player even opens
     */
    private fun handleDirectClickEvent(packageName: String, event: AccessibilityEvent): Boolean {
        val text = event.text.joinToString(" ")
        val desc = event.contentDescription?.toString() ?: ""
        val combined = "$text $desc".trim()
        if (combined.isEmpty()) return false

        when {
            YOUTUBE_PACKAGES.contains(packageName) && BlockPreferences.isYoutubeBlockEnabled(this) -> {
                if (text.equals("Shorts", ignoreCase = true) ||
                    desc.equals("Shorts", ignoreCase = true) ||
                    desc.contains("Play Short", ignoreCase = true) ||
                    desc.contains(", Short", ignoreCase = true)
                ) {
                    triggerBlockAction("YouTube Shorts")
                    return true
                }
            }
            INSTAGRAM_PACKAGES.contains(packageName) && BlockPreferences.isInstagramBlockEnabled(this) -> {
                if (text.equals("Reels", ignoreCase = true) ||
                    desc.equals("Reels", ignoreCase = true) ||
                    desc.contains("Play reel", ignoreCase = true) ||
                    desc.contains("Watch reel", ignoreCase = true) ||
                    desc.contains("Reel by", ignoreCase = true)
                ) {
                    triggerBlockAction("Instagram Reels")
                    return true
                }
            }
            FACEBOOK_PACKAGES.contains(packageName) && BlockPreferences.isFacebookBlockEnabled(this) -> {
                if (text.equals("Reels", ignoreCase = true) ||
                    desc.equals("Reels", ignoreCase = true) ||
                    desc.contains("Watch Reels", ignoreCase = true) ||
                    text.contains("Watch Reels", ignoreCase = true) ||
                    desc.contains("Play reel", ignoreCase = true) ||
                    desc.contains("Reel by ", ignoreCase = true) ||
                    desc.contains("Reels and short videos", ignoreCase = true)
                ) {
                    triggerBlockAction("Facebook Reels")
                    return true
                }
            }
        }
        return false
    }

    /**
     * Blocks YouTube Shorts and places bottom-bar mask strictly over the bottom Shorts button
     */
    private fun handleYoutubeEvent(event: AccessibilityEvent) {
        val className = event.className?.toString() ?: ""

        if (className.contains("ReelWatchActivity", ignoreCase = true) ||
            className.contains("ShortsActivity", ignoreCase = true)
        ) {
            removeTabMask()
            triggerBlockAction("YouTube Shorts")
            return
        }

        val rootNode = rootInActiveWindow ?: return
        val dm = resources.displayMetrics
        val screenHeight = dm.heightPixels
        val screenWidth = dm.widthPixels

        try {
            val scan = scanYoutubeHierarchy(rootNode, screenHeight, screenWidth)

            if (scan.isPlayerActive) {
                removeTabMask()
                triggerBlockAction("YouTube Shorts")
                return
            }

            if (BlockPreferences.isHideShortsButtonEnabled(this) && Settings.canDrawOverlays(this)) {
                val tabBounds = scan.bottomTabBounds
                if (tabBounds != null) {
                    applyTabMask(tabBounds)
                } else {
                    removeTabMask()
                }
            } else {
                removeTabMask()
            }
        } finally {
            rootNode.recycle()
        }
    }

    private data class YoutubeScanResult(
        var isPlayerActive: Boolean = false,
        var bottomTabBounds: Rect? = null
    )

    private fun scanYoutubeHierarchy(
        root: AccessibilityNodeInfo,
        screenHeight: Int,
        screenWidth: Int
    ): YoutubeScanResult {
        val result = YoutubeScanResult()
        val rect = Rect()

        fun visit(node: AccessibilityNodeInfo) {
            if (result.isPlayerActive) return

            val viewId = node.viewIdResourceName ?: ""
            val desc = node.contentDescription?.toString() ?: ""
            val text = node.text?.toString() ?: ""

            // 1. Direct Shorts player container IDs
            if (viewId.contains("shorts_container", ignoreCase = true) ||
                viewId.contains("shorts_player", ignoreCase = true) ||
                viewId.contains("reel_watch_fragment", ignoreCase = true) ||
                viewId.contains("reel_player", ignoreCase = true) ||
                viewId.contains("reel_recycler", ignoreCase = true) ||
                viewId.contains("shorts_pivot", ignoreCase = true)
            ) {
                result.isPlayerActive = true
                return
            }

            // 2. Fallback label unique to YouTube Shorts vertical player
            if (desc.contains("Remix this Short", ignoreCase = true) ||
                text.contains("Remix this Short", ignoreCase = true)
            ) {
                result.isPlayerActive = true
                return
            }

            // 3. Check bottom-bar "Shorts" tab ONLY in bottom 20% of screen
            if (desc.equals("Shorts", ignoreCase = true) || text.equals("Shorts", ignoreCase = true)) {
                node.getBoundsInScreen(rect)
                val isBottomTab = rect.top >= (screenHeight * 0.80).toInt() &&
                    rect.width() in 1..(screenWidth / 3) &&
                    rect.height() in 1..(screenHeight * 0.16).toInt()

                if (isBottomTab) {
                    if (node.isSelected) {
                        result.isPlayerActive = true
                        return
                    }
                    if (result.bottomTabBounds == null) {
                        result.bottomTabBounds = Rect(rect)
                    }
                }
            }

            val childCount = node.childCount
            for (i in 0 until childCount) {
                val child = node.getChild(i) ?: continue
                visit(child)
                child.recycle()
                if (result.isPlayerActive) return
            }
        }

        visit(root)
        return result
    }

    /**
     * Blocks Instagram Reels without false-triggering on Home feed or DMs
     */
    private fun handleInstagramEvent(event: AccessibilityEvent) {
        val className = event.className?.toString() ?: ""

        if (className.contains("ClipsViewerActivity", ignoreCase = true) ||
            className.contains("ReelsViewerActivity", ignoreCase = true) ||
            className.contains("ClipsWatchWhileActivity", ignoreCase = true)
        ) {
            triggerBlockAction("Instagram Reels")
            return
        }

        val rootNode = rootInActiveWindow ?: return
        val dm = resources.displayMetrics
        val screenHeight = dm.heightPixels
        val screenWidth = dm.widthPixels

        try {
            if (isInstagramReelsActive(rootNode, screenHeight, screenWidth)) {
                triggerBlockAction("Instagram Reels")
            }
        } finally {
            rootNode.recycle()
        }
    }

    private fun isInstagramReelsActive(
        root: AccessibilityNodeInfo,
        screenHeight: Int,
        screenWidth: Int
    ): Boolean {
        var foundReelsHeaderTop = false
        var foundAudioOrRemix = false
        val rect = Rect()

        fun visit(node: AccessibilityNodeInfo): Boolean {
            val viewId = node.viewIdResourceName ?: ""
            val desc = node.contentDescription?.toString() ?: ""
            val text = node.text?.toString() ?: ""

            // 1. Direct Clips/Reels viewer IDs
            if (viewId.contains("clips_viewer", ignoreCase = true) ||
                viewId.contains("clips_video_container", ignoreCase = true) ||
                viewId.contains("clips_media_component", ignoreCase = true) ||
                viewId.contains("clips_ufi", ignoreCase = true) ||
                viewId.contains("clips_author_info", ignoreCase = true) ||
                viewId.contains("clips_items_view_pager", ignoreCase = true) ||
                viewId.contains("reel_viewer", ignoreCase = true) ||
                viewId.contains("reel_video_container", ignoreCase = true)
            ) {
                return true
            }

            // 2. Bottom Reels tab selected
            if (desc.equals("Reels", ignoreCase = true) || text.equals("Reels", ignoreCase = true)) {
                node.getBoundsInScreen(rect)
                if (rect.top >= (screenHeight * 0.80).toInt() && node.isSelected) {
                    return true
                }
                if (rect.top in 1..(screenHeight * 0.16).toInt() && rect.left < screenWidth / 2) {
                    foundReelsHeaderTop = true
                }
            }

            // 3. Player controls inside full-screen Reels viewer
            if (desc.contains("Original audio", ignoreCase = true) ||
                text.contains("Original audio", ignoreCase = true) ||
                desc.contains("Remix", ignoreCase = true) ||
                desc.contains("Camera", ignoreCase = true)
            ) {
                foundAudioOrRemix = true
            }

            if (foundReelsHeaderTop && foundAudioOrRemix) {
                return true
            }

            val childCount = node.childCount
            for (i in 0 until childCount) {
                val child = node.getChild(i) ?: continue
                val found = visit(child)
                child.recycle()
                if (found) return true
            }
            return false
        }

        return visit(root)
    }

    /**
     * Blocks Facebook Reels (supports stripped Litho views inside FbMainTabActivity & FB Lite)
     */
    private fun handleFacebookEvent(event: AccessibilityEvent) {
        val className = event.className?.toString() ?: ""

        if (className.contains("FbShortsViewerActivity", ignoreCase = true) ||
            className.contains("FbShortsUnifiedViewerActivity", ignoreCase = true) ||
            className.contains("FbShortsActivity", ignoreCase = true) ||
            className.contains("ReelsMediaViewerActivity", ignoreCase = true) ||
            className.contains("FbShorts", ignoreCase = true) ||
            className.contains("FbReels", ignoreCase = true)
        ) {
            triggerBlockAction("Facebook Reels")
            return
        }

        val rootNode = rootInActiveWindow ?: return
        val dm = resources.displayMetrics
        val screenHeight = dm.heightPixels
        val screenWidth = dm.widthPixels

        try {
            if (isFacebookReelsActive(rootNode, screenHeight, screenWidth)) {
                triggerBlockAction("Facebook Reels")
            }
        } finally {
            rootNode.recycle()
        }
    }

    private fun isFacebookReelsActive(
        root: AccessibilityNodeInfo,
        screenHeight: Int,
        screenWidth: Int
    ): Boolean {
        var hasTopReelsTitle = false
        var hasReelPlayerControl = false
        var hasMainFeedTabs = false
        val rect = Rect()

        fun visit(node: AccessibilityNodeInfo): Boolean {
            val viewId = node.viewIdResourceName ?: ""
            val desc = node.contentDescription?.toString() ?: ""
            val text = node.text?.toString() ?: ""
            val className = node.className?.toString() ?: ""

            // 1. Resource IDs
            if (viewId.contains("fb_shorts", ignoreCase = true) ||
                viewId.contains("fb_reels", ignoreCase = true) ||
                viewId.contains("reel_video", ignoreCase = true) ||
                viewId.contains("reels_viewer", ignoreCase = true) ||
                viewId.contains("shorts_viewer", ignoreCase = true) ||
                viewId.contains("reel_container", ignoreCase = true)
            ) {
                return true
            }

            // 2. Class names in tree
            if (className.contains("FbShorts", ignoreCase = true) ||
                className.contains("ReelsViewer", ignoreCase = true)
            ) {
                return true
            }

            // 3. Unambiguous Facebook Reels viewer labels
            if (desc.contains("Remix this reel", ignoreCase = true) ||
                desc.contains("Remix reel", ignoreCase = true) ||
                desc.contains("Share reel", ignoreCase = true) ||
                desc.contains("Save reel", ignoreCase = true) ||
                desc.contains("More options for reel", ignoreCase = true) ||
                desc.contains("Watch more reels", ignoreCase = true) ||
                text.contains("Watch more reels", ignoreCase = true) ||
                desc.contains("See more reels", ignoreCase = true) ||
                text.contains("See more reels", ignoreCase = true) ||
                desc.contains("Next reel", ignoreCase = true) ||
                desc.equals("Play reel", ignoreCase = true) ||
                text.equals("Play reel", ignoreCase = true) ||
                desc.startsWith("Reel by ", ignoreCase = true) ||
                text.startsWith("Reel by ", ignoreCase = true)
            ) {
                return true
            }

            // Detect if main Facebook navigation tabs are visible (means user is in normal Home feed)
            if (desc.contains("Notifications, tab", ignoreCase = true) ||
                desc.contains("Menu, tab", ignoreCase = true) ||
                desc.contains("Marketplace, tab", ignoreCase = true) ||
                desc.contains("What's on your mind", ignoreCase = true) ||
                text.contains("What's on your mind", ignoreCase = true)
            ) {
                hasMainFeedTabs = true
            }

            // 4. Selected Reels tab OR Top "Reels" header in full-screen viewer
            if (desc.equals("Reels", ignoreCase = true) ||
                text.equals("Reels", ignoreCase = true) ||
                desc.equals("Watch Reels", ignoreCase = true) ||
                text.equals("Watch Reels", ignoreCase = true)
            ) {
                if (node.isSelected) {
                    return true
                }
                node.getBoundsInScreen(rect)
                if (rect.top in 1..(screenHeight * 0.14).toInt() && rect.width() < screenWidth / 2) {
                    hasTopReelsTitle = true
                }
            }

            // 5. Video player controls inside full-screen Facebook Reels
            if (desc.contains("Add a comment", ignoreCase = true) ||
                text.contains("Add a comment", ignoreCase = true) ||
                desc.contains("Original audio", ignoreCase = true) ||
                text.contains("Original audio", ignoreCase = true) ||
                desc.contains("Send in Messenger", ignoreCase = true) ||
                desc.equals("Mute", ignoreCase = true) ||
                desc.equals("Unmute", ignoreCase = true) ||
                desc.equals("Audio", ignoreCase = true)
            ) {
                hasReelPlayerControl = true
            }

            val childCount = node.childCount
            for (i in 0 until childCount) {
                val child = node.getChild(i) ?: continue
                val found = visit(child)
                child.recycle()
                if (found) return true
            }
            return false
        }

        if (visit(root)) return true
        return hasTopReelsTitle && hasReelPlayerControl && !hasMainFeedTabs
    }

    /**
     * Blocks Shorts / Reels / TikTok URLs across Chrome, Samsung Internet, Mi Browser, Brave, Edge, Firefox, Opera
     */
    private fun handleBrowserEvent() {
        val rootNode = rootInActiveWindow ?: return
        val screenHeight = resources.displayMetrics.heightPixels
        val rect = Rect()

        fun scanForBlockedUrl(node: AccessibilityNodeInfo): Boolean {
            val viewId = node.viewIdResourceName ?: ""
            val text = node.text?.toString()?.lowercase() ?: ""

            if (text.isNotEmpty()) {
                val isUrlBar = viewId.contains("url", ignoreCase = true) ||
                    viewId.contains("location_bar", ignoreCase = true) ||
                    viewId.contains("omnibox", ignoreCase = true) ||
                    viewId.contains("address", ignoreCase = true)

                val isNearTop = run {
                    node.getBoundsInScreen(rect)
                    rect.top in 0..(screenHeight * 0.18).toInt()
                }

                if (isUrlBar || isNearTop) {
                    if (text.contains("youtube.com/shorts") ||
                        text.contains("youtu.be/shorts") ||
                        text.contains("/shorts/") ||
                        text.contains("instagram.com/reel") ||
                        text.contains("instagram.com/reels") ||
                        text.contains("facebook.com/reel") ||
                        text.contains("facebook.com/share/r/") ||
                        text.contains("tiktok.com") ||
                        text.contains("snapchat.com/spotlight")
                    ) {
                        return true
                    }
                }
            }

            val childCount = node.childCount
            for (i in 0 until childCount) {
                val child = node.getChild(i) ?: continue
                val found = scanForBlockedUrl(child)
                child.recycle()
                if (found) return true
            }
            return false
        }

        try {
            if (scanForBlockedUrl(rootNode)) {
                triggerBlockAction("Browser Shorts")
            }
        } finally {
            rootNode.recycle()
        }
    }

    /**
     * Blocks WhatsApp Status / Updates tab and Status player
     */
    private fun handleWhatsappEvent(event: AccessibilityEvent) {
        val className = event.className?.toString() ?: ""

        if (className.contains("StatusPlaybackActivity", ignoreCase = true) ||
            className.contains("StatusPlaybackFragment", ignoreCase = true)
        ) {
            triggerBlockAction("WhatsApp Status")
            return
        }

        val rootNode = rootInActiveWindow ?: return
        try {
            if (isWhatsappUpdatesTabSelected(rootNode)) {
                triggerBlockAction("WhatsApp Updates Feed")
            }
        } finally {
            rootNode.recycle()
        }
    }

    private fun isWhatsappUpdatesTabSelected(node: AccessibilityNodeInfo): Boolean {
        val className = node.className?.toString() ?: ""
        if (!className.contains("EditText", ignoreCase = true)) {
            val text = node.text?.toString() ?: ""
            val desc = node.contentDescription?.toString() ?: ""

            val isUpdatesTab = text.equals("Updates", ignoreCase = true) ||
                text.equals("Status", ignoreCase = true) ||
                desc.contains("Updates tab", ignoreCase = true) ||
                desc.contains("Status tab", ignoreCase = true)

            if (isUpdatesTab && node.isSelected) {
                return true
            }
        }

        val childCount = node.childCount
        for (i in 0 until childCount) {
            val child = node.getChild(i) ?: continue
            val found = isWhatsappUpdatesTabSelected(child)
            child.recycle()
            if (found) return true
        }
        return false
    }

    /**
     * Blocks Snapchat Spotlight while allowing Snapchat Chats & Camera
     */
    private fun handleSnapchatEvent() {
        val rootNode = rootInActiveWindow ?: return
        val screenHeight = resources.displayMetrics.heightPixels
        val rect = Rect()

        fun scanSpotlight(node: AccessibilityNodeInfo): Boolean {
            val desc = node.contentDescription?.toString() ?: ""
            val text = node.text?.toString() ?: ""

            if (desc.equals("Spotlight", ignoreCase = true) || text.equals("Spotlight", ignoreCase = true)) {
                if (node.isSelected) return true
                node.getBoundsInScreen(rect)
                if (rect.top in 1..(screenHeight * 0.16).toInt()) {
                    return true
                }
            }

            val childCount = node.childCount
            for (i in 0 until childCount) {
                val child = node.getChild(i) ?: continue
                val found = scanSpotlight(child)
                child.recycle()
                if (found) return true
            }
            return false
        }

        try {
            if (scanSpotlight(rootNode)) {
                triggerBlockAction("Snapchat Spotlight")
            }
        } finally {
            rootNode.recycle()
        }
    }

    /**
     * Prevents disabling or uninstalling ShortsGuard in Settings while Strict Deadline Lockdown is active
     */
    private fun handleLockdownTamperCheck() {
        val rootNode = rootInActiveWindow ?: return
        var mentionsOurApp = false
        var mentionsSensitiveAction = false

        fun scan(node: AccessibilityNodeInfo): Boolean {
            val text = node.text?.toString() ?: ""
            val desc = node.contentDescription?.toString() ?: ""
            val combined = "$text $desc"

            if (combined.contains("ShortsGuard", ignoreCase = true)) {
                mentionsOurApp = true
            }
            if (combined.contains("Uninstall", ignoreCase = true) ||
                combined.contains("Force stop", ignoreCase = true) ||
                combined.contains("Use ShortsGuard", ignoreCase = true) ||
                combined.contains("Accessibility", ignoreCase = true) ||
                combined.contains("Display over other apps", ignoreCase = true) ||
                combined.contains("Appear on top", ignoreCase = true)
            ) {
                mentionsSensitiveAction = true
            }

            if (mentionsOurApp && mentionsSensitiveAction) {
                return true
            }

            val childCount = node.childCount
            for (i in 0 until childCount) {
                val child = node.getChild(i) ?: continue
                val found = scan(child)
                child.recycle()
                if (found) return true
            }
            return false
        }

        try {
            if (scan(rootNode)) {
                triggerBlockAction("Lockdown Settings Guard")
            }
        } finally {
            rootNode.recycle()
        }
    }

    /**
     * Places dark pill cover directly over the bottom-bar Shorts button
     */
    private fun applyTabMask(bounds: Rect) {
        mainHandler.post {
            try {
                if (windowManager == null) return@post
                if (isTabMaskAttached && lastTabMaskBounds == bounds) return@post

                lastTabMaskBounds.set(bounds)

                val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                } else {
                    @Suppress("DEPRECATION")
                    WindowManager.LayoutParams.TYPE_PHONE
                }

                val params = WindowManager.LayoutParams(
                    bounds.width(),
                    bounds.height(),
                    bounds.left,
                    bounds.top,
                    layoutType,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.START
                }

                if (tabMaskView == null) {
                    tabMaskView = TextView(this).apply {
                        text = "🔒"
                        textSize = 13f
                        gravity = Gravity.CENTER
                        setTextColor(Color.parseColor("#64748B"))
                        setBackgroundColor(Color.parseColor("#0F0F0F"))
                        setOnClickListener {
                            Toast.makeText(applicationContext, "🛡️ Shorts Tab Locked!", Toast.LENGTH_SHORT).show()
                        }
                    }
                }

                if (!isTabMaskAttached) {
                    windowManager?.addView(tabMaskView, params)
                    isTabMaskAttached = true
                } else {
                    windowManager?.updateViewLayout(tabMaskView, params)
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun removeTabMask() {
        mainHandler.post {
            try {
                if (isTabMaskAttached && tabMaskView != null && windowManager != null) {
                    windowManager?.removeView(tabMaskView)
                    isTabMaskAttached = false
                    lastTabMaskBounds.setEmpty()
                }
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Shows an instant full-screen "BLOCKED" shield so zero video frames can be watched
     */
    private fun showShieldOverlay(source: String, isLockdown: Boolean) {
        if (!BlockPreferences.isHideShortsButtonEnabled(this) || !Settings.canDrawOverlays(this)) {
            return
        }

        mainHandler.post {
            try {
                if (windowManager == null) return@post

                if (shieldOverlayView == null) {
                    val container = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER
                        setBackgroundColor(Color.parseColor("#F50F172A"))
                        setPadding(64, 64, 64, 64)
                    }

                    val iconText = TextView(this).apply {
                        text = "🛡️"
                        textSize = 56f
                        gravity = Gravity.CENTER
                    }

                    val titleText = TextView(this).apply {
                        textSize = 22f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(Color.WHITE)
                        gravity = Gravity.CENTER
                        setPadding(0, 24, 0, 12)
                    }

                    val subtitleText = TextView(this).apply {
                        textSize = 15f
                        setTextColor(Color.parseColor("#94A3B8"))
                        gravity = Gravity.CENTER
                    }

                    container.addView(iconText)
                    container.addView(titleText)
                    container.addView(subtitleText)

                    shieldOverlayView = container
                    shieldTitleView = titleText
                    shieldSubtitleView = subtitleText
                }

                shieldTitleView?.text = "$source Blocked"
                shieldSubtitleView?.text = if (isLockdown) {
                    val remaining = BlockPreferences.getRemainingLockdownMillis(this)
                    "🔒 Strict Lockdown Active (${BlockPreferences.formatRemainingTime(remaining)} left)\nReturning to safe view..."
                } else {
                    "Short-form content is disabled by ShortsGuard.\nReturning to safe view..."
                }

                if (!isShieldAttached) {
                    val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    } else {
                        @Suppress("DEPRECATION")
                        WindowManager.LayoutParams.TYPE_PHONE
                    }

                    val params = WindowManager.LayoutParams(
                        WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.MATCH_PARENT,
                        layoutType,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                        PixelFormat.TRANSLUCENT
                    )
                    windowManager?.addView(shieldOverlayView, params)
                    isShieldAttached = true
                }

                mainHandler.removeCallbacks(hideShieldRunnable)
                mainHandler.postDelayed(hideShieldRunnable, 1100)
            } catch (_: Exception) {
            }
        }
    }

    private fun removeShieldOverlay() {
        mainHandler.post {
            try {
                if (isShieldAttached && shieldOverlayView != null && windowManager != null) {
                    windowManager?.removeView(shieldOverlayView)
                    isShieldAttached = false
                }
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Covers the screen with Shield Overlay, immediately executes BACK, and records stats
     */
    private fun triggerBlockAction(source: String) {
        lastActionTime = System.currentTimeMillis()
        val isLockdown = BlockPreferences.isLockdownActive(this)

        showShieldOverlay(source, isLockdown)
        performGlobalAction(GLOBAL_ACTION_BACK)

        val todayCount = BlockPreferences.incrementBlockedCount(this)

        mainHandler.post {
            val message = if (isLockdown) {
                val remaining = BlockPreferences.getRemainingLockdownMillis(this)
                val timeStr = BlockPreferences.formatRemainingTime(remaining)
                "🔒 LOCKDOWN ($timeStr left) — $source blocked!"
            } else {
                "🛡️ $source blocked! ($todayCount blocked today)"
            }

            Toast.makeText(
                applicationContext,
                message,
                Toast.LENGTH_SHORT
            ).show()
        }
    }
}
