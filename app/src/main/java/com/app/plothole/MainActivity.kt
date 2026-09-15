package com.app.plothole

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.content.res.AssetManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.os.Looper
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.app.plothole.databinding.ActivityMainBinding
import com.google.android.gms.location.*

class MainActivity : AppCompatActivity(), SensorEventListener {

    private lateinit var binding: ActivityMainBinding

    // Sensor Variables
    private lateinit var sensorManager: SensorManager
    private var linearAccelSensor: Sensor? = null
    private val zBuffer = FloatArray(50)
    private var bufferIndex = 0
    private var isModelReady = false

    // Location Variables
    private lateinit var fusedLocationClient: FusedLocationProviderClient
    private var currentSpeedKmh: Float = 0.0f

    // Permission request launcher
    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        if (permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true) {
            startLocationUpdates()
        } else {
            binding.sampleText.text = "Error: Location permission required."
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // 1. Boot up the model
        isModelReady = initModel(assets)

        // 2. Initialize Sensors
        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        linearAccelSensor = sensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)

        // 3. Initialize Location Client
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)
        checkPermissionsAndStartLocation()
    }

    private fun checkPermissionsAndStartLocation() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            == PackageManager.PERMISSION_GRANTED) {
            startLocationUpdates()
        } else {
            requestPermissionLauncher.launch(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            )
        }
    }

    @SuppressLint("MissingPermission")
    private fun startLocationUpdates() {
        // Poll GPS roughly every 1 second
        val locationRequest = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000).build()

        fusedLocationClient.requestLocationUpdates(
            locationRequest,
            locationCallback,
            Looper.getMainLooper()
        )
    }

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(locationResult: LocationResult) {
            for (location in locationResult.locations) {
                // Android location.speed is in meters/second. Convert to km/h.
                if (location.hasSpeed()) {
                    currentSpeedKmh = location.speed * 3.6f
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        linearAccelSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_FASTEST)
        }
    }

    override fun onPause() {
        super.onPause()
        sensorManager.unregisterListener(this)
        fusedLocationClient.removeLocationUpdates(locationCallback)
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (!isModelReady || event == null) return

        if (event.sensor.type == Sensor.TYPE_LINEAR_ACCELERATION) {
            zBuffer[bufferIndex] = event.values[2]
            bufferIndex++

            if (bufferIndex == 50) {
                // Pass BOTH the vibration array and current speed to C++
                val predictedClass = predict(zBuffer, currentSpeedKmh)
                binding.sampleText.text = "Speed: ${"%.1f".format(currentSpeedKmh)} km/h | RI Class: $predictedClass"
                bufferIndex = 0
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    // Updated JNI Signature to accept speed
    external fun initModel(assetManager: AssetManager): Boolean
    external fun predict(features: FloatArray, speedKmh: Float): Int

    companion object {
        init {
            System.loadLibrary("plothole")
        }
    }
}