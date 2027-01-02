package com.agroplan

import android.Manifest
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.webkit.WebResourceRequest
import android.webkit.WebResourceError
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

@Composable
fun FarmLocationPickerDialog(
    initialLocation: FarmLocation,
    arabic: Boolean,
    onSelect: (FarmLocation) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var selected by remember(initialLocation) { mutableStateOf(initialLocation) }
    var searching by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var mapView by remember { mutableStateOf<WebView?>(null) }
    DisposableEffect(Unit) {
        onDispose {
            mapView?.stopLoading()
            mapView?.destroy()
            mapView = null
        }
    }

    fun updatePin(location: FarmLocation) {
        selected = location
        mapView?.evaluateJavascript("window.setFarmMarker(${location.latitude},${location.longitude});", null)
    }

    fun useLocation(location: Location) {
        updatePin(
            FarmLocation(
                name = if (arabic) "موقعي الحالي" else "Current location",
                latitude = location.latitude,
                longitude = location.longitude,
                source = FarmLocation.Source.GPS
            )
        )
    }

    fun requestCurrentLocation() {
        val manager = context.getSystemService(LocationManager::class.java)
        val hasFine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!hasFine && !hasCoarse) {
            status = if (arabic) "اسمح بالموقع لاستخدام GPS." else "Allow location access to use GPS."
            return
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val provider = when {
                    manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
                    hasFine && manager.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
                    else -> null
                }
                if (provider == null) {
                    status = if (arabic) "فعّل خدمات الموقع أو اختر نقطة من الخريطة." else "Enable location services or choose a point on the map."
                    return
                }
                manager.getCurrentLocation(provider, null, context.mainExecutor) { location ->
                    if (location != null) useLocation(location)
                    else status = if (arabic) "تعذر تحديد الموقع الحالي؛ جرّب الخريطة أو البحث." else "Could not determine your location; use the map or search."
                }
            } else {
                val provider = when {
                    manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
                    hasFine && manager.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
                    else -> null
                }
                val lastLocation = provider?.let { manager.getLastKnownLocation(it) }
                if (lastLocation != null) useLocation(lastLocation)
                else if (provider != null) {
                    var resolved = false
                    val listener = object : LocationListener {
                        override fun onLocationChanged(location: Location) {
                            resolved = true
                            manager.removeUpdates(this)
                            useLocation(location)
                        }

                        override fun onProviderEnabled(provider: String) = Unit
                        override fun onProviderDisabled(provider: String) {
                            status = if (arabic) "تعذر الوصول لمزود الموقع؛ اختر نقطة من الخريطة." else "Location provider is unavailable; choose a map point."
                        }

                        @Deprecated("Deprecated by Android")
                        override fun onStatusChanged(provider: String?, statusCode: Int, extras: Bundle?) = Unit
                    }
                    manager.requestSingleUpdate(provider, listener, Looper.getMainLooper())
                    Handler(Looper.getMainLooper()).postDelayed({
                        manager.removeUpdates(listener)
                        if (!resolved) {
                            status = if (arabic) "انتهت مهلة تحديد الموقع؛ جرّب الخريطة أو البحث." else "Location timed out; use the map or search."
                        }
                    }, 12000L)
                } else {
                    status = if (arabic) "لا يوجد موقع حديث؛ جرّب الخريطة أو البحث." else "No recent location; use the map or search."
                }
            }
        } catch (_: SecurityException) {
            status = if (arabic) "تعذر الوصول للموقع؛ تحقق من إذن GPS." else "Location access failed; check GPS permission."
        } catch (_: IllegalArgumentException) {
            status = if (arabic) "تعذر تحديد موقع الجهاز؛ اختر نقطة من الخريطة." else "Device location is unavailable; choose a point on the map."
        }
    }

    val locationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        if (it[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            it[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        ) requestCurrentLocation()
        else status = if (arabic) "تم رفض إذن الموقع. يمكنك اختيار الموقع من الخريطة." else "Location permission was denied. You can choose on the map."
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (arabic) "موقع الأرض" else "Plot location") },
        text = {
            Column(
                Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        label = { Text(if (arabic) "ابحث عن مكان أو عنوان" else "Search a place or address") }
                    }
                    OutlinedButton(
                        enabled = query.isNotBlank() && !searching,
                        onClick = {
                            searching = true
                            status = ""
                            scope.launch {
                                try {
                                    val result = withContext(Dispatchers.IO) { searchLocation(query.trim()) }
                                    if (result == null) {
                                        status = if (arabic) "لم يتم العثور على المكان. جرّب اسم مدينة أو عنواناً آخر." else "No match found. Try another city or address."
                                    } else updatePin(result.copy(source = FarmLocation.Source.SEARCH))
                                } catch (error: Exception) {
                                    status = if (arabic) "تعذر البحث عن الموقع: ${error.localizedMessage ?: error.javaClass.simpleName}" else "Location search failed: ${error.localizedMessage ?: error.javaClass.simpleName}"
                                } finally {
                                    searching = false
                                }
                            }
                        }
                    ) {
                        if (searching) CircularProgressIndicator(Modifier.height(18.dp), strokeWidth = 2.dp)
                        else Text(if (arabic) "بحث" else "Search")
                    }
                }
                OutlinedButton(
                    onClick = {
                        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                        if (fine || coarse) requestCurrentLocation()
                        else locationPermission.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(if (arabic) "استخدم موقعي الحالي" else "Use current location") }
                AndroidView(
                    modifier = Modifier.fillMaxWidth().height(270.dp),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = false
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                                    handleMapSelection(request.url)

                                override fun onReceivedError(
                                    view: WebView,
                                    request: WebResourceRequest,
                                    error: WebResourceError
                                ) {
                                    if (request.isForMainFrame) {
                                        status = if (arabic) "تعذر تحميل الخريطة؛ يمكنك استخدام البحث أو الموقع الحالي." else "Map failed to load; use search or current location."
                                    }
                                }

                                @Suppress("DEPRECATION")
                                override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean =
                                    handleMapSelection(Uri.parse(url))

                                private fun handleMapSelection(uri: Uri): Boolean {
                                    if (uri.scheme != "agroplan") return false
                                    val latitude = uri.getQueryParameter("lat")?.toDoubleOrNull() ?: return true
                                    val longitude = uri.getQueryParameter("lon")?.toDoubleOrNull() ?: return true
                                    if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return true
                                    updatePin(
                                        FarmLocation(
                                            "${formatCoordinate(latitude)}, ${formatCoordinate(longitude)}",
                                            latitude,
                                            longitude,
                                            FarmLocation.Source.MAP
                                        )
                                    )
                                    return true
                                }
                            }
                            mapView = this
                            loadDataWithBaseURL("https://unpkg.com/", mapHtml(initialLocation), "text/html", "UTF-8", null)
                        }
                    }
                )
                Text(
                    "${selected.name} • ${formatCoordinate(selected.latitude)}, ${formatCoordinate(selected.longitude)}",
                    modifier = Modifier.fillMaxWidth()
                )
                if (status.isNotBlank()) Text(status, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(onClick = { onSelect(selected); onDismiss() }) {
                Text(if (arabic) "حفظ الموقع" else "Save location")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(if (arabic) "إلغاء" else "Cancel") }
        },
        shape = RoundedCornerShape(24.dp)
    )
}

private fun formatCoordinate(value: Double): String = String.format(Locale.US, "%.5f", value)

private fun searchLocation(query: String): FarmLocation? {
    val encoded = URLEncoder.encode(query, Charsets.UTF_8.name())
    val connection = (URL("https://nominatim.openstreetmap.org/search?format=jsonv2&limit=1&q=$encoded").openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = 10000
        readTimeout = 15000
        setRequestProperty("User-Agent", "AgroPlan Android farm-location picker")
        setRequestProperty("Accept", "application/json")
    }
    val response = try {
        val code = connection.responseCode
        val body = (if (code in 200..299) connection.inputStream else connection.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code !in 200..299) error("Nominatim HTTP $code")
        JSONArray(body).optJSONObject(0) ?: return null
    } finally {
        connection.disconnect()
    }
    val latitude = response.optString("lat").toDoubleOrNull() ?: return null
    val longitude = response.optString("lon").toDoubleOrNull() ?: return null
    return FarmLocation(
        response.optString("display_name").ifBlank { query },
        latitude,
        longitude,
        FarmLocation.Source.SEARCH
    )
}

private fun mapHtml(location: FarmLocation): String = """
    <!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no">
    <link rel="stylesheet" href="https://unpkg.com/leaflet@1.9.4/dist/leaflet.css">
    <style>html,body,#map{height:100%;margin:0;background:#e5efe8} .leaflet-container{font:14px sans-serif}</style>
    <script src="https://unpkg.com/leaflet@1.9.4/dist/leaflet.js"></script></head>
    <body><div id="map"></div><script>
    const map=L.map('map',{zoomControl:true}).setView([${location.latitude},${location.longitude}],6);
    L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png',{
      maxZoom:19,attribution:'&copy; OpenStreetMap'
    }).addTo(map);
    let marker=L.marker([${location.latitude},${location.longitude}]).addTo(map);
    function setFarmMarker(lat,lon){marker.setLatLng([lat,lon]);map.setView([lat,lon],Math.max(map.getZoom(),8));}
    map.on('click',function(e){
      marker.setLatLng(e.latlng);
      window.location.href='agroplan://select?lat='+e.latlng.lat+'&lon='+e.latlng.lng;
    });
    </script></body></html>
""".trimIndent()
