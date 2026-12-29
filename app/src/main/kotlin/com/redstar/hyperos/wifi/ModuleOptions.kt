package com.redstar.hyperos.wifi

/** Pass one consistent snapshot to the hooked processes, including the master switch. */
data class ModuleOptions(
    val enabled: Boolean = true,
    val controlCenter: Boolean = true,
    val settingsGestures: Boolean = true,
    val keepDisconnected: Boolean = true,
    val multilineIp: Boolean = true,
) {
    val tileActive get() = enabled && controlCenter
    val gesturesActive get() = enabled && settingsGestures
    val pauseOnDisconnect get() = keepDisconnected && (tileActive || gesturesActive)
    val ipActive get() = enabled && multilineIp

    fun encode(): Int = (if (enabled) ENABLED else 0) or
        (if (controlCenter) CONTROL_CENTER else 0) or
        (if (settingsGestures) SETTINGS else 0) or
        (if (keepDisconnected) KEEP_DISCONNECTED else 0) or
        (if (multilineIp) MULTILINE_IP else 0)

    companion object {
        private const val ENABLED = 1
        private const val CONTROL_CENTER = 2
        private const val SETTINGS = 4
        private const val KEEP_DISCONNECTED = 8
        private const val MULTILINE_IP = 16

        fun decode(flags: Int) = ModuleOptions(
            enabled = flags and ENABLED != 0,
            controlCenter = flags and CONTROL_CENTER != 0,
            settingsGestures = flags and SETTINGS != 0,
            keepDisconnected = flags and KEEP_DISCONNECTED != 0,
            multilineIp = flags and MULTILINE_IP != 0,
        )
    }
}

enum class Scope(val packageName: String) {
    SYSTEM_UI("com.android.systemui"),
    SETTINGS("com.android.settings"),
}

/** Only an ordered reply from the current host process counts, never a saved flag. */
enum class HookStatus(val resultCode: Int) {
    NO_REPLY(0), PARTIAL(1), READY(2), UNSUPPORTED(3);

    companion object {
        fun installed(first: Boolean, second: Boolean): HookStatus = when {
            first && second -> READY
            first || second -> PARTIAL
            else -> UNSUPPORTED
        }

        fun fromResult(code: Int) = entries.firstOrNull { it.resultCode == code } ?: NO_REPLY
    }
}
