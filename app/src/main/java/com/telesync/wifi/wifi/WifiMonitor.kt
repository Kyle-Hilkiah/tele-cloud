package com.telesync.wifi.wifi

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class WifiState(
    val isConnectedToWifi: Boolean = false,
    val currentSsid: String? = null,
    val locationPermissionGranted: Boolean = false,
    val backgroundLocationGranted: Boolean = false,
    val isLocationEnabled: Boolean = false,
    val isCaptivePortal: Boolean = false,
    val hasValidatedInternet: Boolean = true
) {
    fun matchesTargetSsid(targetSsid: String): Boolean {
        if (!isConnectedToWifi || targetSsid.isBlank()) return false
        val current = currentSsid ?: return false
        return current.trim().equals(targetSsid.trim(), ignoreCase = true)
    }

    fun matchesAnyTrustedSsid(trustedSsids: Collection<String>): Boolean {
        return matchedTrustedSsid(trustedSsids) != null
    }

    fun matchedTrustedSsid(trustedSsids: Collection<String>): String? {
        if (!isConnectedToWifi || trustedSsids.isEmpty()) return null
        val current = currentSsid?.trim() ?: return null
        return trustedSsids.firstOrNull { it.trim().equals(current, ignoreCase = true) }?.trim()
    }

    val needsCaptivePortalLogin: Boolean
        get() = isConnectedToWifi && (isCaptivePortal || !hasValidatedInternet)
}

class WifiMonitor(
    private val context: Context,
    private val onWifiChanged: ((WifiState) -> Unit)? = null
) {
    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val wifiManager =
        context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    private val locationManager =
        context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    private val _wifiState = MutableStateFlow(readCurrentWifiState())
    val wifiState: StateFlow<WifiState> = _wifiState.asStateFlow()

    @Volatile
    private var registered = false

    @Volatile
    private var cachedCallbackSsid: String? = null

    @Volatile
    private var cachedCallbackNetwork: Network? = null

    private val networkCallback: ConnectivityManager.NetworkCallback =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            object : ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {
                override fun onCapabilitiesChanged(
                    network: Network,
                    networkCapabilities: NetworkCapabilities
                ) {
                    val info = networkCapabilities.transportInfo as? WifiInfo
                    val cleaned = cleanSsid(info?.ssid)
                    if (cleaned != null) {
                        cachedCallbackSsid = cleaned
                        cachedCallbackNetwork = network
                    } else if (cachedCallbackNetwork != network) {
                        cachedCallbackSsid = null
                        cachedCallbackNetwork = network
                    }
                    val captive = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)
                    val validated = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                    updateState(
                        isWifi = true,
                        ssidFromInfo = cleaned ?: cachedCallbackSsid,
                        isCaptivePortal = captive,
                        hasValidatedInternet = validated
                    )
                }

                override fun onLost(network: Network) {
                    if (cachedCallbackNetwork == null || cachedCallbackNetwork == network) {
                        cachedCallbackSsid = null
                        cachedCallbackNetwork = null
                    }
                    updateState(
                        isWifi = false,
                        ssidFromInfo = null,
                        isCaptivePortal = false,
                        hasValidatedInternet = true
                    )
                }
            }
        } else {
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    refresh()
                }

                override fun onCapabilitiesChanged(
                    network: Network,
                    networkCapabilities: NetworkCapabilities
                ) {
                    refresh()
                }

                override fun onLost(network: Network) {
                    cachedCallbackSsid = null
                    cachedCallbackNetwork = null
                    updateState(isWifi = false, ssidFromInfo = null)
                }
            }
        }

    fun startMonitoring() {
        if (registered) return
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build()
        runCatching {
            connectivityManager.registerNetworkCallback(request, networkCallback)
            registered = true
        }
        refresh()
    }

    fun stopMonitoring() {
        if (!registered) return
        runCatching {
            connectivityManager.unregisterNetworkCallback(networkCallback)
        }
        registered = false
    }

    /**
     * Re-registers the Android 12+ location-aware NetworkCallback so the OS immediately
     * re-delivers WifiInfo.ssid after Location permission or GPS is turned on.
     */
    fun reregisterCallbackIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && registered) {
            stopMonitoring()
            startMonitoring()
        }
    }

    fun refresh(): WifiState {
        val prev = _wifiState.value
        val state = readCurrentWifiState()
        _wifiState.value = state
        // If we are on Wi-Fi with location enabled/granted, yet SSID is still null on Android 12+,
        // re-register FLAG_INCLUDE_LOCATION_INFO callback so Android delivers the real SSID.
        if (state.isConnectedToWifi &&
            state.currentSsid == null &&
            state.locationPermissionGranted &&
            state.isLocationEnabled &&
            (!prev.locationPermissionGranted || !prev.isLocationEnabled || cachedCallbackSsid == null)
        ) {
            reregisterCallbackIfNeeded()
        }
        return _wifiState.value
    }

    private fun updateState(
        isWifi: Boolean,
        ssidFromInfo: String?,
        isCaptivePortal: Boolean = false,
        hasValidatedInternet: Boolean = true
    ) {
        val cleaned = cleanSsid(ssidFromInfo) ?: if (isWifi) readLegacySsid() else null
        if (isWifi && cleaned != null) {
            cachedCallbackSsid = cleaned
        } else if (!isWifi) {
            cachedCallbackSsid = null
            cachedCallbackNetwork = null
        }
        val newState = WifiState(
            isConnectedToWifi = isWifi,
            currentSsid = cleaned,
            locationPermissionGranted = hasFineLocationPermission(),
            backgroundLocationGranted = hasBackgroundLocationPermission(),
            isLocationEnabled = isLocationServiceEnabled(),
            isCaptivePortal = isWifi && isCaptivePortal,
            hasValidatedInternet = !isWifi || hasValidatedInternet
        )
        val previous = _wifiState.value
        _wifiState.value = newState
        if (previous.currentSsid != newState.currentSsid ||
            previous.isConnectedToWifi != newState.isConnectedToWifi ||
            previous.hasValidatedInternet != newState.hasValidatedInternet
        ) {
            onWifiChanged?.invoke(newState)
        }
    }

    fun readCurrentWifiState(): WifiState {
        val activeNetwork = connectivityManager.activeNetwork
        val caps = activeNetwork?.let { connectivityManager.getNetworkCapabilities(it) }
        val isWifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        val captive = isWifi && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)
        val validated = !isWifi || caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)

        val ssid = if (isWifi) {
            val fromCaps = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                (caps.transportInfo as? WifiInfo)?.ssid
            } else {
                null
            }
            val direct = cleanSsid(fromCaps) ?: readLegacySsid()
            if (direct != null) {
                cachedCallbackSsid = direct
                cachedCallbackNetwork = activeNetwork
                direct
            } else if (cachedCallbackNetwork == null || cachedCallbackNetwork == activeNetwork) {
                // On Android 12-14 (including Infinix XOS 14), getNetworkCapabilities() strips SSID
                // while NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) delivers it — keep it intact!
                cachedCallbackSsid
            } else {
                null
            }
        } else {
            cachedCallbackSsid = null
            cachedCallbackNetwork = null
            null
        }

        return WifiState(
            isConnectedToWifi = isWifi,
            currentSsid = ssid,
            locationPermissionGranted = hasFineLocationPermission(),
            backgroundLocationGranted = hasBackgroundLocationPermission(),
            isLocationEnabled = isLocationServiceEnabled(),
            isCaptivePortal = captive,
            hasValidatedInternet = validated
        )
    }

    fun openCaptivePortalLogin(): Boolean {
        return runCatching {
            val intent = android.content.Intent(
                android.content.Intent.ACTION_VIEW,
                android.net.Uri.parse("http://connectivitycheck.gstatic.com/generate_204")
            ).apply {
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    @Suppress("DEPRECATION")
    private fun readLegacySsid(): String? {
        if (!hasFineLocationPermission()) return null
        return runCatching {
            cleanSsid(wifiManager.connectionInfo?.ssid)
        }.getOrNull()
    }

    private fun cleanSsid(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim().removeSurrounding("\"")
        if (trimmed.equals("<unknown ssid>", ignoreCase = true) || trimmed.isBlank()) {
            return null
        }
        return trimmed
    }

    private fun hasFineLocationPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun hasBackgroundLocationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_BACKGROUND_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            hasFineLocationPermission()
        }
    }

    private fun isLocationServiceEnabled(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            locationManager.isLocationEnabled
        } else {
            true
        }
    }
}
