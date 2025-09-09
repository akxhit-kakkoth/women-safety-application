package com.example.women_security_app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Geocoder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.telephony.SmsManager
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.*
import java.util.*

class ShakeService : Service(), SensorEventListener {

    private lateinit var sensorManager: SensorManager
    private var acceleration = 0f
    private var currentAcceleration = 0f
    private var lastAcceleration = 0f
    private var shakeTimestamp: Long = 0

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundService()

        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.also { accelerometer ->
            sensorManager.registerListener(
                this,
                accelerometer,
                SensorManager.SENSOR_DELAY_NORMAL
            )
        }

        acceleration = 10f
        currentAcceleration = SensorManager.GRAVITY_EARTH
        lastAcceleration = SensorManager.GRAVITY_EARTH

        return START_STICKY
    }

    private fun startForegroundService() {
        val channelId = "shake_service_channel"
        val channelName = "Shake Service Channel"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(channelId, channelName, NotificationManager.IMPORTANCE_DEFAULT)
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }

        val notification: Notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle("Women Safety App")
            .setContentText("Shake detection is active.")
            .setSmallIcon(R.drawable.ic_baseline_mic_24)
            .build()

        startForeground(1, notification)
    }

    override fun onSensorChanged(event: SensorEvent?) {
        event?.let {
            val x = it.values[0]
            val y = it.values[1]
            val z = it.values[2]
            lastAcceleration = currentAcceleration
            currentAcceleration = Math.sqrt((x * x + y * y + z * z).toDouble()).toFloat()
            val delta: Float = currentAcceleration - lastAcceleration
            acceleration = acceleration * 0.9f + delta

            if (acceleration > 15) {
                val now = System.currentTimeMillis()
                if (now - shakeTimestamp < 10000) {
                    return
                }
                shakeTimestamp = now
                getLocationAndSendSms()
            }
        }
    }

    private fun getLocationAndSendSms() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            return
        }

        val fusedLocationProviderClient = LocationServices.getFusedLocationProviderClient(this)

        fusedLocationProviderClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, CancellationTokenSource().token)
            .addOnSuccessListener { location ->
                location?.let {
                    val geocoder = Geocoder(this, Locale.getDefault())
                    val address = try {
                        geocoder.getFromLocation(it.latitude, it.longitude, 1)?.firstOrNull()?.getAddressLine(0) ?: "Location details not found"
                    } catch (e: Exception) {
                        "Location (lat: ${it.latitude}, lon: ${it.longitude}) - Address not available."
                    }
                    sendSmsToFirebaseContacts(address)
                } ?: sendSmsToFirebaseContacts("Could not fetch location.")
            }
            .addOnFailureListener {
                sendSmsToFirebaseContacts("Failed to get location: ${it.message}")
            }
    }

    private fun sendSmsToFirebaseContacts(location: String) {
        val message = "EMERGENCY! My current location is: $location"
        val currentUser = FirebaseAuth.getInstance().currentUser
        if (currentUser == null) {
            showToast("Not logged in, cannot send alert.")
            return
        }

        val dbRef = FirebaseDatabase.getInstance().reference
            .child("User")
            .child(currentUser.uid)
            .child("EmergencyContacts")

        dbRef.addListenerForSingleValueEvent(object: ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                var smsSent = false
                if (!snapshot.exists()) {
                    showToast("Shake detected, but no emergency contacts are saved.")
                    return
                }
                for (contactSnapshot in snapshot.children) {
                    val contact = contactSnapshot.getValue(Contact::class.java)
                    contact?.number?.let {
                        try {
                            val smsManager = getSystemService(SmsManager::class.java)
                            // *** THIS IS THE FIX: ADDING "+91" ***
                            smsManager.sendTextMessage("+91$it", null, message, null, null)
                            smsSent = true
                        } catch (e: Exception) {
                            // Log error or handle it
                        }
                    }
                }
                if (smsSent) {
                    showToast("Shake detected! Alert SMS sent!")
                } else {
                    showToast("Shake detected, but no valid contacts found.")
                }
            }
            override fun onCancelled(error: DatabaseError) {
                showToast("Could not access contacts.")
            }
        })
    }

    private fun showToast(message: String) {
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    override fun onBind(intent: Intent?): IBinder? = null
}