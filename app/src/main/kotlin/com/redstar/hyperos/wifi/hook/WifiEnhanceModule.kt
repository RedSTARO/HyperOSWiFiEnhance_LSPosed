package com.redstar.hyperos.wifi.hook

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.WifiConfiguration
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.redstar.hyperos.wifi.HookStatus
import com.redstar.hyperos.wifi.ModuleConfig
import com.redstar.hyperos.wifi.ModuleOptions
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface

/**
 * Modern (libxposed API 102) module enhancing HyperOS 4 WiFi gestures:
 *
 * - Control center (SystemUI): tapping the connected WLAN tile normally toggles the whole
 *   radio off (`MiuiWifiTile#handleClick` -> `setWifiEnabled(!value)`). With the module
 *   enabled and a live connection, the tap disconnects the network instead and keeps the
 *   radio on; the stock long-press (open the WLAN panel) is untouched.
 * - Settings (com.android.settings): tapping the connected entry normally opens the
 *   password share sheet (`MiuiWifiSettings#miuiHandleClick` -> `showTapShareSheetDialog`).
 *   With the module enabled the tap disconnects instead, and the stock click behaviour
 *   (share / sign-in) moves to long-press, fired at detection with a subtle vibration
 *   while the finger is still held. A tap disconnect also suppresses HyperOS
 *   auto-reconnect until a manual reconnect. The connected entry's summary is
 *   replaced with 单击断开连接，长按分享密码.
 * - Control center WLAN panel: intercept only the connected WifiEntry, not other
 *   selected quick settings items (Bluetooth, secondary WLAN, etc.).
 *
 * Unconnected entries and a disabled radio keep the stock behaviour everywhere.
 */
class WifiEnhanceModule : XposedModule() {

    private var hostContext: Context? = null
    private var lastRefreshAt = 0L
    private var pendingLoaders: List<ClassLoader> = emptyList()

    @Volatile
    private var options = ModuleOptions(enabled = false)

    /** Set by the Settings long-press hook so the click path replays the stock action. */
    private val longPressOverride = java.util.concurrent.atomic.AtomicBoolean(false)

    /** Set when a long-press fired at detection; swallows the release click. */
    private val suppressNextClick = java.util.concurrent.atomic.AtomicBoolean(false)

    /** Press start of the in-flight press (see [hookSettingsClicks]). */
    private val lastPressDownAt = java.util.concurrent.atomic.AtomicLong(-1L)

    /** True once the detected long-press has fired for the in-flight press. */
    private val pressFired = java.util.concurrent.atomic.AtomicBoolean(false)

    /** True when the click hook replayed the stock action for the in-flight press. */
    private val stockReplayed = java.util.concurrent.atomic.AtomicBoolean(false)

    override fun onModuleLoaded(param: XposedModuleInterface.ModuleLoadedParam) {
        Log.i(TAG, "onModuleLoaded api=${getApiVersion()} fw=${getFrameworkName()}")
    }

    override fun onPackageLoaded(param: XposedModuleInterface.PackageLoadedParam) {
        Log.i(TAG, "onPackageLoaded pkg=${param.packageName} first=${param.isFirstPackage}")
        val status = when (param.packageName) {
            TARGET_SYSTEMUI -> {
                pendingLoaders = listOfNotNull(param.defaultClassLoader).distinct()
                HookStatus.installed(hookControlCenterTile(), hookControlCenterPanel())
            }
            TARGET_SETTINGS -> {
                pendingLoaders = listOfNotNull(param.defaultClassLoader).distinct()
                val gestures = hookSettingsClicks()
                val hints = hookSettingsHints()
                HookStatus.installed(gestures && hints, hookSettingsDetailIp())
            }
            else -> return
        }

        // Context resolution touches ActivityThread/PackageManager which re-enters
        // onPackageLoaded during classloader creation, so defer it to the main looper.
        val packageName = param.packageName
        Handler(android.os.Looper.getMainLooper()).post {
            val context = hostContext() ?: return@post
            hostContext = context
            reloadOptions(context)
            runCatching { registerRefreshReceiver(context, packageName, status) }
                .onFailure { Log.w(TAG, "refresh receiver unavailable, falling back to polling", it) }
        }
    }

    /**
     * Control center: the WLAN big tile is backed by `MiuiWifiTile`; `handleClick` toggles
     * the radio and `handleSecondaryClick` (long-press) opens the WLAN panel. Intercept the
     * click only while connected: disconnect the network and keep the radio on.
     */
    private fun hookControlCenterTile(): Boolean {
        return runCatching {
            val loader = pendingLoaders.first()
            val clazz = Class.forName(TILE_CLASS, false, loader)
            val expandable = Class.forName(EXPANDABLE_CLASS, false, loader)
            val method = clazz.getDeclaredMethod("handleClick", expandable)
            Log.i(TAG, "resolved $clazz#${method.name}")
            hook(method).intercept { chain ->
                refreshOptionsIfStale()
                if (options.tileActive && disconnectWifi("tile")) null else chain.proceed()
            }
        }.onFailure { Log.e(TAG, "control center hook failed", it) }.isSuccess
    }

    /** Use the WLAN adapter, not the shared QS row listener or global touch dispatch. */
    private fun hookControlCenterPanel(): Boolean {
        return runCatching {
            val loader = pendingLoaders.first()
            val adapter = Class.forName("$TILE_CLASS\$WifiDetailAdapter", false, loader)
            val item = Class.forName("com.android.systemui.qs.QSDetailContent\$Item", false, loader)
            val getTag = item.getMethod("getTag")
            val wifiEntry = Class.forName("com.android.wifitrackerlib.WifiEntry", false, loader)
            for (name in listOf("onDetailItemClick", "onDetailItemDisconnect")) {
                hook(adapter.getDeclaredMethod(name, item)).intercept { chain ->
                    refreshOptionsIfStale()
                    val entry = runCatching { getTag.invoke(chain.getArg(0)) }.getOrNull()
                    if (options.tileActive && entry != null && wifiEntry.isInstance(entry) &&
                        entryState(entry) == CONNECTED_STATE && disconnectWifi("panel", entry)
                    ) null else chain.proceed()
                }
            }
        }.onFailure { Log.e(TAG, "panel hook failed", it) }.isSuccess
    }

    /**
     * Settings: `MiuiWifiSettings#miuiHandleClick` dispatches list clicks; for a connected
     * entry it shares the password (or signs in). Intercept it to disconnect, and replay the
     * stock action on long-press, detected from the press duration measured by the touch
     * dispatch hook below (the entry card never reports a view long-click).
     */
    private fun hookSettingsClicks(): Boolean {
        return runCatching {
            val loader = pendingLoaders.first()
            val fragmentClass = Class.forName(SETTINGS_FRAGMENT_CLASS, false, loader)
            val preferenceClass = Class.forName(PREFERENCE_CLASS, false, loader)

            val handleClick = fragmentClass.getDeclaredMethod("miuiHandleClick", preferenceClass)
            hook(handleClick).intercept { chain ->
                refreshOptionsIfStale()
                val pref = chain.getArg(0)
                val entry = pref?.takeIf { isEntryPreference(it) }?.let(::wifiEntryOf)
                if (options.gesturesActive && entry != null && entryState(entry) == CONNECTED_STATE) {
                    if (suppressNextClick.getAndSet(false)) {
                        // The long-press already opened the stock action while the finger
                        // was held; swallow the release click.
                        Log.i(TAG, "settings release click swallowed after detection")
                        true
                    } else if (longPressOverride.getAndSet(false)) {
                        // Long-press replay: run the stock click action (share / sign-in).
                        stockReplayed.set(true)
                        Log.i(TAG, "settings long-press -> stock click action")
                        chain.proceed()
                    } else {
                        if (disconnectWifi("settings", entry)) true else chain.proceed()
                    }
                } else {
                    // Let the stock connect path re-enable selection. Merely opening a
                    // prompt, cancelling it or choosing a different network must not do so.
                    chain.proceed()
                }
            }

            // The connected entry card (miuix HyperCardView) never delivers a view
            // long-click, so press duration is measured from touch events below and the
            // click hook classifies tap vs long-press. This hook is a second, independent
            // signal for entries whose view does report a long-click: fire the stock
            // action at that detection immediately (deduplicated with the timed check).
            val onLongClick = Class.forName(ENTRY_PREFERENCE_CLASS, false, pendingLoaders.first())
                .getMethod("onLongClick", View::class.java)
            hook(onLongClick).intercept { chain ->
                refreshOptionsIfStale()
                val pref = chain.thisObject
                val view = chain.getArg(0) as? View
                if (options.gesturesActive && pref != null && isEntryConnected(pref) && view != null) {
                    fireDetectedLongPress(view)
                } else if (options.gesturesActive && pref != null && isEntryConnected(pref)) {
                    longPressOverride.set(true)
                }
                chain.proceed()
            }

            // The entry card (miuix HyperCardView) handles taps and long-presses itself
            // and only ever reports a click; track the in-flight press here (DOWN/UP on
            // dispatch, which every view in the touch chain sees) and fire a long-press
            // from a timed check while the finger is still held.
            // Every dispatch level of one press updates lastPressDownAt, so the timed
            // check verifies the press is still in flight and held long enough instead
            // of comparing timestamps; pressFired deduplicates the checks.
            val viewClass = Class.forName("android.view.View", false, ClassLoader.getSystemClassLoader())
            val dispatchTouch = viewClass.getDeclaredMethod("dispatchTouchEvent", MotionEvent::class.java)
            hook(dispatchTouch).intercept { chain ->
                val view = chain.thisObject as? View
                val motion = chain.getArg(0) as? MotionEvent
                val action = motion?.actionMasked?.let { it and MotionEvent.ACTION_MASK } ?: -1
                if (action == MotionEvent.ACTION_DOWN) {
                    lastPressDownAt.set(SystemClock.uptimeMillis())
                    // A new press supersedes any leftover state from a previous press.
                    suppressNextClick.set(false)
                    longPressOverride.set(false)
                    stockReplayed.set(false)
                    pressFired.set(false)
                    // Connected-entry rows mark 已连接 in contentDescription; schedule a
                    // detection-time check so the stock action opens while held.
                    val row = view?.let { highestConnectedAncestor(it) }
                    if (row != null) refreshOptionsIfStale()
                    if (row != null && options.gesturesActive) {
                        row.postDelayed({
                            val down = lastPressDownAt.get()
                            if (down != -1L &&
                                SystemClock.uptimeMillis() - down >= LONG_PRESS_THRESHOLD_MS
                            ) {
                                fireDetectedLongPress(row)
                            }
                        }, LONG_PRESS_THRESHOLD_MS)
                    }
                } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    lastPressDownAt.set(-1L)
                }
                chain.proceed()
            }
        }.onFailure { Log.e(TAG, "settings hooks failed", it) }.isSuccess
    }

    /** Both hosts use the framework's selection state; no SSID list or cross-process cache. */
    private fun hookSettingsHints(): Boolean = runCatching {
        val loader = pendingLoaders.first()
        val pref = Class.forName(ENTRY_PREFERENCE_CLASS, false, loader)
        val holder = Class.forName("androidx.preference.PreferenceViewHolder", false, loader)
        val itemView = holder.getField("itemView")
        hook(pref.getDeclaredMethod("onBindViewHolder", holder)).intercept { chain ->
            // Stock binding resets recycled text, visibility and the row's TalkBack label.
            val result = chain.proceed()
            refreshOptionsIfStale()
            runCatching {
                val entry = chain.thisObject?.let(::wifiEntryOf) ?: return@runCatching
                val row = itemView.get(chain.getArg(0)) as? View ?: return@runCatching
                val summary = row.findViewById<TextView>(android.R.id.summary) ?: return@runCatching
                if (options.gesturesActive && entryState(entry) == CONNECTED_STATE) {
                    summary.text = SHARE_HINT_TEXT
                } else {
                    val hint = pauseHint(entry) ?: return@runCatching
                    // HyperOS explicitly hides this view for ordinary disconnected rows.
                    summary.text = hint
                    summary.visibility = View.VISIBLE
                    row.contentDescription = listOfNotNull(row.contentDescription, hint).joinToString("，")
                }
            }.onFailure { Log.w(TAG, "WLAN row hint unavailable", it) }
            result
        }

        val detail = Class.forName(SETTINGS_DETAIL_FRAGMENT_CLASS, false, loader)
        val wifiEntry = detail.getDeclaredField("mWifiEntry").apply { isAccessible = true }
        val getView = detail.getMethod("getView")
        val autoConnectId = Class.forName("com.android.settings.R\$id", false, loader)
            .getField("auto_connect").getInt(null)
        val secondaryStyle = Class.forName("com.android.settings.R\$style", false, loader)
            .getField("Miuix_AppCompat_TextAppearance_List_Secondary_Preference").getInt(null)
        val update = detail.getDeclaredMethod("updateAutoConnect")
        val save = detail.getDeclaredMethod("saveAutoConnect", Boolean::class.javaPrimitiveType)
        for (method in listOf(update, save)) {
            hook(method).intercept { chain ->
                val result = chain.proceed()
                refreshOptionsIfStale()
                runCatching {
                    val view = getView.invoke(chain.thisObject) as? View ?: return@runCatching
                    val row = view.findViewById<View>(autoConnectId) ?: return@runCatching
                    // An explicit preference edit supersedes the pause. Do not touch the
                    // SlidingButton, its checked state, or its change listener.
                    val hint = if (method == update && row.visibility == View.VISIBLE) {
                        wifiEntry.get(chain.thisObject)?.let(::pauseHint)
                    } else null
                    bindDetailHint(row, secondaryStyle, hint)
                }.onFailure { Log.w(TAG, "network details hint unavailable", it) }
                result
            }
        }
    }.onFailure { Log.e(TAG, "settings hints hook failed", it) }.isSuccess

    private fun pauseHint(entry: Any): String? {
        if (!options.pauseOnDisconnect || entryState(entry) != DISCONNECTED_STATE) return null
        val config = entryConfig(entry) ?: return null
        if (config.networkId < 0 || config.status != WifiConfiguration.Status.DISABLED) return null
        val status = config.javaClass.getMethod("getNetworkSelectionStatus").invoke(config) ?: return null
        if (entry.javaClass.getMethod("hasAdminRestrictions").invoke(entry) == true) return null
        return manualDisconnectHint(
            disableReason = status.javaClass.getMethod("getNetworkSelectionDisableReason").invoke(status) as Int,
            hasEverConnected = status.javaClass.getMethod("hasEverConnected").invoke(status) as Boolean,
            autoJoinEnabled = entry.javaClass.getMethod("isAutoJoinEnabled").invoke(entry) as Boolean,
        )
    }

    private fun bindDetailHint(row: View, secondaryStyle: Int, hint: String?) {
        val group = row.parent as? LinearLayout ?: return
        if (group.orientation != LinearLayout.VERTICAL) return
        val existing = group.findViewWithTag<TextView>(DETAIL_HINT_TAG)
        if (hint == null) {
            if (existing != null) group.removeView(existing)
            return
        }
        val label = existing ?: TextView(row.context).apply {
            tag = DETAIL_HINT_TAG
            setTextAppearance(secondaryStyle)
            setPaddingRelative(row.paddingStart, 0, row.paddingEnd, row.paddingBottom)
            group.addView(this, group.indexOfChild(row) + 1)
        }
        label.text = hint
    }

    /**
     * Detail page ("网络详情"): the IP cell shows every address squeezed into one
     * (marquee-truncated) line. Rebuild the summary so IPv4 and each IPv6 address get
     * their own line (IPv4 first), and keep the cell's value TextView multi-line instead
     * of the forced single-line/marquee style.
     */
    private fun hookSettingsDetailIp(): Boolean {
        return runCatching {
            val loader = pendingLoaders.first()
            val fragmentClass = Class.forName(SETTINGS_DETAIL_FRAGMENT_CLASS, false, loader)
            val formatIp = fragmentClass.getDeclaredMethod(
                "formatIpAddresses",
                Class.forName("android.net.LinkProperties", false, ClassLoader.getSystemClassLoader()),
                Class.forName("android.net.StaticIpConfiguration", false, ClassLoader.getSystemClassLoader()),
            )
            hook(formatIp).intercept { chain ->
                refreshOptionsIfStale()
                val original = chain.proceed() as? CharSequence
                if (options.ipActive && !original.isNullOrEmpty()) {
                    splitIpLines(original.toString())
                } else {
                    original
                }
            }

            // The grid cell's value TextView is forced single-line (marquee) when laid
            // out, whichever path applies that style; undo it whenever the text is
            // multi-line (IPv4 / each IPv6 on its own line).
            val textViewClass = TextView::class.java
            val setSingleLine = textViewClass.getDeclaredMethod(
                "setSingleLine", Boolean::class.javaPrimitiveType,
            )
            hook(setSingleLine).intercept { chain ->
                val tv = chain.thisObject as? TextView
                val single = chain.getArg(0) as? Boolean ?: true
                chain.proceed()
                if (options.ipActive && single && tv != null && isMultiline(tv)) {
                    tv.setSingleLine(false)
                    tv.setMaxLines(MAX_IP_LINES)
                    tv.setEllipsize(null)
                }
            }
            val setEllipsize = textViewClass.methods.first { it.name == "setEllipsize" }
            hook(setEllipsize).intercept { chain ->
                val tv = chain.thisObject as? TextView
                chain.proceed()
                if (options.ipActive && tv != null && chain.getArg(0) != null && isMultiline(tv)) {
                    tv.setEllipsize(null)
                }
            }
        }.onFailure { Log.e(TAG, "settings detail ip hooks failed", it) }.isSuccess
    }

    /** IPv4 first, then every IPv6 address, one per line. */
    private fun splitIpLines(raw: String): String {
        val tokens = raw.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val ipv4 = tokens.filter { !it.contains(':') }
        val ipv6 = tokens.filter { it.contains(':') }
        val ordered = ipv4 + ipv6
        return if (ordered.isEmpty()) raw else ordered.joinToString("\n")
    }

    private fun isMultiline(tv: TextView): Boolean =
        runCatching { tv.text.toString().contains('\n') }.getOrDefault(false)

    private fun isEntryPreference(pref: Any): Boolean {
        val entryClass = runCatching {
            Class.forName(ENTRY_PREFERENCE_CLASS, false, pendingLoaders.first())
        }.getOrNull() ?: return false
        return entryClass.isInstance(pref)
    }

    private fun wifiEntryOf(pref: Any): Any? = runCatching {
        pref.javaClass.getMethod("getWifiEntry").invoke(pref)
    }.getOrNull()

    private fun entryState(entry: Any): Int? = runCatching {
        entry.javaClass.getMethod("getConnectedState").invoke(entry) as? Int
    }.getOrNull()

    private fun isEntryConnected(pref: Any): Boolean =
        wifiEntryOf(pref)?.let(::entryState) == CONNECTED_STATE

    private fun entryConfig(entry: Any): WifiConfiguration? = runCatching {
        entry.javaClass.getMethod("getWifiConfiguration").invoke(entry) as? WifiConfiguration
    }.getOrNull()

    private fun entryNetworkId(entry: Any): Int? {
        entryConfig(entry)?.networkId?.takeIf { it >= 0 }?.let { return it }
        // An unsaved connection can have WifiInfo but no WifiConfiguration.
        val info = runCatching { entry.javaClass.getMethod("getWifiInfo").invoke(entry) }
            .recoverCatching { entry.javaClass.getField("mWifiInfo").get(entry) }.getOrNull()
        return (info as? WifiInfo)?.networkId?.takeIf { it >= 0 }
    }

    /** Highest ancestor of [view] whose contentDescription marks the connected entry. */
    private fun highestConnectedAncestor(view: View): View? {
        var best: View? = null
        var current: View? = view
        var guard = 0
        while (current != null && guard++ < 8) {
            if (current.contentDescription?.contains("已连接") == true) best = current
            current = current.parent as? View
        }
        return best
    }

    /**
     * Long-press fired at detection time (whichever signal arrives first): a subtle
     * vibration, then the stock click action replayed while the finger is still held.
     * The release click is suppressed when the replay already ran, so it does not
     * disconnect; otherwise it replays the stock action from [longPressOverride].
     */
    private fun fireDetectedLongPress(view: View) {
        if (!options.gesturesActive) return
        if (!pressFired.compareAndSet(false, true)) return
        subtleTick(view)
        longPressOverride.set(true)
        stockReplayed.set(false)
        val clicked = runCatching { view.performClick() }.getOrDefault(false)
        if (stockReplayed.get() && clicked) {
            suppressNextClick.set(true)
            Log.i(TAG, "settings long-press detected -> stock action fired while held")
        } else {
            // performClick did not reach the click hook; let the release click replay
            // the stock action instead (longPressOverride stays set).
            Log.w(TAG, "long-press detected but replay deferred to release (clicked=$clicked)")
        }
    }

    /** Short, low-amplitude tick: delicate feedback at long-press detection. */
    private fun subtleTick(view: View) {
        runCatching {
            val vibrator = view.context.getSystemService(Vibrator::class.java)
            if (vibrator != null && vibrator.hasVibrator()) {
                vibrator.vibrate(VibrationEffect.createOneShot(SUBTLE_TICK_MS, SUBTLE_TICK_AMPLITUDE))
            } else {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
        }.onFailure { Log.w(TAG, "subtle haptic failed", it) }
    }

    /** Only the privileged Settings/SystemUI hosts reach this path. Never enumerate saved networks. */
    @Suppress("DEPRECATION")
    private fun disconnectWifi(source: String, entry: Any? = null): Boolean {
        val wifi = (hostContext ?: hostContext())?.getSystemService(WifiManager::class.java) ?: return false
        val rowId = if (entry == null) null else entryNetworkId(entry) ?: return false
        val result = runCatching {
            disconnectCurrentNetwork(
                rowNetworkId = rowId,
                keepDisconnected = options.pauseOnDisconnect,
                currentId = { if (wifi.isWifiEnabled) wifi.connectionInfo?.networkId ?: -1 else -1 },
                disableNetwork = { id ->
                    val accepted = runCatching { wifi.disableNetwork(id) }.getOrDefault(false)
                    if (!accepted) Log.w(TAG, "$source: selection pause rejected, trying disconnect only")
                    accepted
                },
                disconnect = wifi::disconnect,
            )
        }.onFailure { Log.w(TAG, "$source: disconnect failed", it) }.getOrDefault(DisconnectResult.FAILED)
        Log.i(TAG, "$source tap -> $result")
        // Do not turn the radio off if a disconnect was attempted but rejected.
        return result != DisconnectResult.NOT_CONNECTED
    }

    private fun reloadOptions(context: Context): Boolean {
        lastRefreshAt = SystemClock.uptimeMillis()
        options = ModuleConfig.readFromHost(context) ?: return false
        return true
    }

    private fun refreshOptionsIfStale() {
        if (SystemClock.uptimeMillis() - lastRefreshAt < REFRESH_TTL_MS) return
        hostContext?.let(::reloadOptions)
    }

    private fun registerRefreshReceiver(context: Context, packageName: String, status: HookStatus) {
        val isMainProcess = Application.getProcessName() == packageName
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                // Other processes such as Settings:remote must not mask a missing main process.
                if (reloadOptions(ctx) && isMainProcess && isOrderedBroadcast) {
                    resultCode = status.resultCode
                }
            }
        }
        ContextCompat.registerReceiver(
            context, receiver, IntentFilter(ModuleConfig.ACTION_REFRESH),
            ModuleConfig.REFRESH_PERMISSION, null, ContextCompat.RECEIVER_EXPORTED,
        )
    }

    private fun hostContext(): Context? = runCatching {
        val activityThread = Class.forName("android.app.ActivityThread")
        // Prefer the application context (correct package attribution for binder calls);
        // fall back to the system context, which is only used to reach the main looper.
        (activityThread.getMethod("currentApplication").invoke(null) as? Context)
            ?: activityThread.getMethod("currentActivityThread").invoke(null)?.let { thread ->
                thread.javaClass.getMethod("getSystemContext").invoke(thread) as? Context
            }
    }.getOrNull()

    companion object {
        const val TAG = "WifiEnhance"
        const val TARGET_SYSTEMUI = "com.android.systemui"
        const val TARGET_SETTINGS = "com.android.settings"
        const val TILE_CLASS = "com.android.systemui.qs.tiles.MiuiWifiTile"
        const val EXPANDABLE_CLASS = "com.android.systemui.animation.Expandable"
        const val SETTINGS_FRAGMENT_CLASS = "com.android.settings.wifi.MiuiWifiSettings"
        const val SETTINGS_DETAIL_FRAGMENT_CLASS = "com.android.settings.wifi.MiuiWifiDetailFragment"
        const val ENTRY_PREFERENCE_CLASS = "com.android.settings.wifi.MiuiWifiEntryPreference"
        const val PREFERENCE_CLASS = "androidx.preference.Preference"
        const val REFRESH_TTL_MS = 3000L
        const val DISCONNECTED_STATE = 0
        const val CONNECTED_STATE = 2
        private const val DETAIL_HINT_TAG = "com.redstar.hyperos.wifi.pause_hint"
        /** Press duration (ms) at/above which a click on an entry counts as long-press. */
        const val LONG_PRESS_THRESHOLD_MS = 500L
        /** Summary hint replacing the stock 点击分享密码 on connected entries. */
        const val SHARE_HINT_TEXT = "单击断开连接，长按分享密码"
        /** Duration (ms) and amplitude (0-255) of the delicate long-press tick. */
        const val SUBTLE_TICK_MS = 25L
        const val SUBTLE_TICK_AMPLITUDE = 100
        const val MAX_IP_LINES = 6
    }
}
