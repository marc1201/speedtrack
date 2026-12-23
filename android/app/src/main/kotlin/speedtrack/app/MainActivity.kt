package speedtrack.app

import android.Manifest
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts

class MainActivity : ComponentActivity() {
    private lateinit var monitor: SpeedMonitor

    private val permissionRequest =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { monitor.permissionAnswered() }

    private val askPermission = {
        permissionRequest.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // The screen stays on while the app shows, as on iOS.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // The process's monitor, in which a path being recorded outlives this activity.
        monitor = SpeedMonitor.shared(this)
        monitor.askPermission = askPermission
        val settings = Settings(this)
        // The process's countries for OpenStreetMap, whose downloads outlive this activity too.
        val countryMaps = CountryMapStore.shared(this)
        setContent { SpeedtrackApp(monitor, settings, countryMaps) }
    }

    // Location and motion while the app is on screen, and location off screen only while a path is
    // recorded.
    override fun onStart() {
        super.onStart()
        monitor.start()
    }

    override fun onStop() {
        monitor.stop()
        super.onStop()
    }

    override fun onDestroy() {
        // The monitor outlives this activity, so it must not keep it.
        if (monitor.askPermission === askPermission) monitor.askPermission = null
        super.onDestroy()
    }
}
