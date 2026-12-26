package com.redstar.hyperos.wifi.hook

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.wifi.WifiConfiguration
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.SystemClock
import android.util.Log
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.MotionEvent
import android.widget.CheckedTextView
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
 * - Control center WLAN panel (opened by long-pressing the tile): tapping the connected
 *   entry normally launches the network details (`launchWifiDetailsSetting`); with the
 *   module enabled it disconnects instead, matching the Settings behaviour.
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
                HookStatus.installed(hookSettingsClicks(), hookSettingsDetailIp())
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
                if (options.tileActive && isWifiConnectedNow()) {
                    runCatching { disconnectWifi() }
                        .onFailure { Log.w(TAG, "tile disconnect failed", it) }
                    Log.i(TAG, "tile tap -> disconnect")
                } else {
                    chain.proceed()
                }
            }
        }.onFailure { Log.e(TAG, "control center hook failed", it) }.isSuccess
    }

    /**
     * Control center WLAN panel (opened by long-pressing the tile): clicking the connected
     * entry launches the network details via
     * `InternetDetailsContentController#launchWifiDetailsSetting` (both delegate
     * implementations route through it). Intercept it and disconnect instead while
     * connected; unconnected entries keep the stock connect flow.
     */
    private fun hookControlCenterPanel(): Boolean {
        return runCatching {
            val loader = pendingLoaders.first()
            val controllerClass = Class.forName(PANEL_CONTROLLER_CLASS, false, loader)
            val launch = controllerClass.getDeclaredMethod(
                "launchWifiDetailsSetting",
                View::class.java,
                String::class.java,
            )
            hook(launch).intercept { chain ->
                refreshOptionsIfStale()
                if (options.tileActive && isWifiConnectedNow()) {
                    Log.i(TAG, "panel connected entry tap -> disconnect (details path)")
                    runCatching { disconnectWifi() }
                        .onFailure { Log.w(TAG, "panel disconnect failed", it) }
                } else {
                    chain.proceed()
                }
            }

            // The current panel renders rows through `QSDetailContent$Adapter`; its row
            // click listener decides disconnect vs. open-details from the bound item.
            // Intercept it and disconnect while the row is the connected (selected) one.
            val rowClickClass = Class.forName(ROW_CLICK_CLASS, false, loader)
            val itemField = rowClickClass.getDeclaredField("\$item").apply { isAccessible = true }
            val rowOnClick = rowClickClass.getDeclaredMethod("onClick", View::class.java)
            hook(rowOnClick).intercept { chain ->
                refreshOptionsIfStale()
                val item = runCatching { itemField.get(chain.thisObject) }.getOrNull()
                val selected = runCatching {
                    item?.javaClass?.getField("selected")?.getBoolean(item)
                }.getOrNull() == true
                if (options.tileActive && selected) {
                    Log.i(TAG, "panel connected entry tap -> disconnect (row)")
                    runCatching { disconnectWifi() }
                        .onFailure { Log.w(TAG, "panel disconnect failed", it) }
                } else {
                    chain.proceed()
                }
            }
            // The connected row reports its state through contentDescription
            // ("<ssid>, 已连接"); swallow its UP event so the stock click (open details /
            // settings) never runs and the tap only disconnects.
            val viewClass = Class.forName("android.view.View", false, ClassLoader.getSystemClassLoader())
            val dispatchTouch = viewClass.getDeclaredMethod("dispatchTouchEvent", MotionEvent::class.java)
            hook(dispatchTouch).intercept { chain ->
                val view = chain.thisObject as? View
                val motion = chain.getArg(0) as? MotionEvent
                val action = motion?.actionMasked?.let { it and MotionEvent.ACTION_MASK } ?: -1
                val connectedRowUp = view != null && action == MotionEvent.ACTION_UP &&
                    view.contentDescription?.contains("已连接") == true
                if (connectedRowUp) {
                    refreshOptionsIfStale()
                    if (options.tileActive) {
                        Log.i(TAG, "panel connected row tap -> disconnect")
                        runCatching { disconnectWifi() }
                            .onFailure { Log.w(TAG, "panel disconnect failed", it) }
                        false
                    } else {
                        chain.proceed()
                    }
                } else {
                    chain.proceed()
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
                val entry = pref?.takeIf { isEntryPreference(it) }
                val connected = entry != null && isEntryConnected(entry)
                if (options.gesturesActive && entry != null && connected) {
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
                        Log.i(TAG, "settings tap -> disconnect")
                        runCatching { disconnectFrom(entry) }
                            .onFailure { Log.w(TAG, "settings disconnect failed", it) }
                        true
                    }
                } else {
                    if (options.autoJoinManaged && entry != null && !connected) {
                        // Manual reconnect: undo the auto-join suppression a tap applied.
                        restoreAutoJoinForEntry(entry)
                    }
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

            val bindClass = Class.forName(ENTRY_PREFERENCE_CLASS, false, loader)
            val onBindViewHolder = bindClass.getDeclaredMethod(
                "onBindViewHolder",
                Class.forName("androidx.preference.PreferenceViewHolder", false, loader),
            )
            val summaryId = runCatching {
                Class.forName("com.android.settings.R\$id", false, loader)
                    .getField("summary").getInt(null)
            }.getOrElse { ANDROID_ID_SUMMARY_FALLBACK }
            hook(onBindViewHolder).intercept { chain ->
                chain.proceed()
                refreshOptionsIfStale()
                val pref = chain.thisObject
                val holder = chain.getArg(0)
                val connected = pref != null &&
                    (isEntryConnected(pref) || matchesCurrentNetwork(pref))
                if (options.gesturesActive && connected) {
                    val itemView = holder?.let { memberView(it, "itemView", "getItemView", "getView") }
                        ?: memberView(pref, "itemView", "getItemView")
                    val textView = summaryTextViewOf(itemView, summaryId)
                    textView?.setText(SHARE_HINT_TEXT)
                }
            }
        }.onFailure { Log.e(TAG, "settings hooks failed", it) }.isSuccess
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

    /**
     * First View-valued field or no-arg method named among [names] on [obj]'s class
     * hierarchy (field/method names differ across preference implementations).
     */
    private fun memberView(obj: Any, vararg names: String): View? {
        var cls: Class<*>? = obj.javaClass
        while (cls != null && cls != Object::class.java) {
            for (name in names) {
                val byField = runCatching {
                    cls.getDeclaredField(name).apply { isAccessible = true }.get(obj) as? View
                }.getOrNull()
                if (byField != null) return byField
                val byMethod = runCatching {
                    cls.getDeclaredMethod(name).apply { isAccessible = true }.invoke(obj) as? View
                }.getOrNull()
                if (byMethod != null) return byMethod
            }
            cls = cls.superclass
        }
        return null
    }

    /**
     * The summary TextView of [itemView]: by [summaryId] when that id is used,
     * otherwise the first plain TextView that is not the SSID title
     * (CheckedTextView).
     */
    private fun summaryTextViewOf(itemView: View?, summaryId: Int): TextView? {
        if (itemView == null) return null
        val byId = itemView.findViewById(summaryId) as? TextView
        if (byId != null) return byId
        return findPlainTextView(itemView, 0)
    }

    private fun findPlainTextView(view: View, depth: Int): TextView? {
        if (depth > 4) return null
        val group = view as? android.view.ViewGroup ?: return null
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i) ?: continue
            if (child is CheckedTextView) continue
            if (child is TextView) return child
            val nested = findPlainTextView(child, depth + 1)
            if (nested != null) return nested
        }
        return null
    }

    /** True when [pref]'s entry is the network the radio is currently connected to. */
    private fun matchesCurrentNetwork(pref: Any): Boolean = runCatching {
        val entry = pref.javaClass.getMethod("getWifiEntry").invoke(pref) ?: return false
        val ssid = (entry.javaClass.getMethod("getSsid").invoke(entry) as? String)?.trim('"')
            ?: return false
        val context = hostContext() ?: hostContext ?: return false
        val wifi = context.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return false
        val info = wifi.connectionInfo ?: return false
        wifi.isWifiEnabled && info.networkId != -1 && info.ssid.trim('"') == ssid
    }.getOrDefault(false)

    /** Connected = preference reports connected AND the tracker entry state is CONNECTED. */
    private fun isEntryConnected(pref: Any): Boolean {
        val reported = runCatching {
            pref.javaClass.getMethod("isConnected").invoke(pref) as? Boolean
        }.getOrNull() ?: false
        if (!reported) return false
        val entry = runCatching {
            pref.javaClass.getMethod("getWifiEntry").invoke(pref)
        }.getOrNull() ?: return false
        val state = runCatching {
            entry.javaClass.getMethod("getConnectedState").invoke(entry) as? Int
        }.getOrNull() ?: -1
        return state == CONNECTED_STATE
    }

    private fun disconnectFrom(pref: Any) {
        val context = runCatching {
            pref.javaClass.getMethod("getContext").invoke(pref) as? Context
        }.getOrNull() ?: hostContext() ?: hostContext
        val wifi = context?.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val networkId = runCatching { wifi?.connectionInfo?.networkId }.getOrNull() ?: -1
        wifi?.disconnect()
        suppressAutoReconnect(networkId)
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

    /** First public field among [names] of [obj] (field names differ across API levels). */
    private fun reflectField(obj: Any, vararg names: String): java.lang.reflect.Field? {
        var field: java.lang.reflect.Field? = null
        for (name in names) {
            field = runCatching { obj.javaClass.getField(name) }.getOrNull()
            if (field != null) break
        }
        return field
    }

    private fun readSsid(config: Any): String? =
        runCatching {
            val field = reflectField(config, "SSID", "ssid") ?: return@runCatching null
            (field.get(config) as? String)?.trim('"')
        }.getOrNull()

    private fun readAutoJoin(config: Any): Boolean? =
        runCatching {
            val field = reflectField(config, "autoJoin", "allowAutojoin") ?: return@runCatching null
            field.getBoolean(config)
        }.getOrNull()

    // Executed only by Settings or SystemUI. Check the host's grant, not the module
    // manifest: the dashboard must never request access to location or saved networks.
    @SuppressLint("MissingPermission")
    private fun savedNetworks(context: Context, wifi: WifiManager): List<WifiConfiguration> {
        if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            return emptyList()
        }
        return try {
            wifi.configuredNetworks.orEmpty()
        } catch (_: SecurityException) {
            emptyList()
        }
    }

    private fun suppressAutoReconnect(networkId: Int) {
        if (!options.autoJoinManaged || networkId == -1) return
        runCatching {
            val context = hostContext() ?: hostContext ?: return
            val wifi = context.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
            val config = savedNetworks(context, wifi).firstOrNull { it.networkId == networkId } ?: return
            val autoJoinField = reflectField(config, "autoJoin", "allowAutojoin") ?: return
            if (autoJoinField.getBoolean(config)) {
                autoJoinField.setBoolean(config, false)
                wifi.updateNetwork(config)
                Log.i(TAG, "auto-reconnect suppressed for netId=$networkId")
            }
        }.onFailure { Log.w(TAG, "suppress auto-reconnect failed", it) }
    }

    /** Manual reconnect path: undo the auto-join suppression a tap disconnect applied. */
    private fun restoreAutoJoinForEntry(pref: Any) {
        runCatching {
            val entry = pref.javaClass.getMethod("getWifiEntry").invoke(pref) ?: return
            val ssid = (entry.javaClass.getMethod("getSsid").invoke(entry) as? String)?.trim('"')
                ?: return
            val context = hostContext() ?: hostContext ?: return
            val wifi = context.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
            val config = savedNetworks(context, wifi).firstOrNull {
                readSsid(it) == ssid && readAutoJoin(it) == false
            } ?: return
            reflectField(config, "autoJoin", "allowAutojoin")?.setBoolean(config, true)
            wifi.updateNetwork(config)
            Log.i(TAG, "auto-join restored")
        }.onFailure { Log.w(TAG, "restore auto-join failed", it) }
    }

    /** Live-connection check used by the SystemUI hook (radio on + association). */
    private fun isWifiConnectedNow(): Boolean = runCatching {
        val context = hostContext() ?: hostContext
        val wifi = context?.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val info = wifi?.connectionInfo
        wifi?.isWifiEnabled == true && info != null && info.networkId != -1
    }.getOrDefault(false)

    private fun disconnectWifi() {
        val context = hostContext() ?: hostContext
        val wifi = context?.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val networkId = runCatching { wifi?.connectionInfo?.networkId }.getOrNull() ?: -1
        wifi?.disconnect()
        suppressAutoReconnect(networkId)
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
        const val PANEL_CONTROLLER_CLASS =
            "com.android.systemui.qs.tiles.dialog.InternetDetailsContentController"
        const val ROW_CLICK_CLASS =
            "com.android.systemui.qs.QSDetailContent\$Adapter\$onBindViewHolder$1$5"
        const val SETTINGS_FRAGMENT_CLASS = "com.android.settings.wifi.MiuiWifiSettings"
        const val SETTINGS_DETAIL_FRAGMENT_CLASS = "com.android.settings.wifi.MiuiWifiDetailFragment"
        const val ENTRY_PREFERENCE_CLASS = "com.android.settings.wifi.MiuiWifiEntryPreference"
        const val PREFERENCE_CLASS = "androidx.preference.Preference"
        const val REFRESH_TTL_MS = 3000L
        const val CONNECTED_STATE = 2
        /** Press duration (ms) at/above which a click on an entry counts as long-press. */
        const val LONG_PRESS_THRESHOLD_MS = 500L
        /** Summary hint replacing the stock 点击分享密码 on connected entries. */
        const val SHARE_HINT_TEXT = "单击断开连接，长按分享密码"
        /** android.R.id.summary — fallback when settings R$id is unavailable. */
        const val ANDROID_ID_SUMMARY_FALLBACK = 0x01020016
        /** Duration (ms) and amplitude (0-255) of the delicate long-press tick. */
        const val SUBTLE_TICK_MS = 25L
        const val SUBTLE_TICK_AMPLITUDE = 100
        const val MAX_IP_LINES = 6
    }
}
