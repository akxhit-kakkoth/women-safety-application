package com.example.women_security_app

import android.Manifest
import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.location.Geocoder
import android.media.AudioRecord
import android.os.Build
import android.os.Bundle
import android.os.CountDownTimer
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent
import android.telephony.SmsManager
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.google.android.material.switchmaterial.SwitchMaterial
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.*
import org.tensorflow.lite.support.audio.TensorAudio
import org.tensorflow.lite.support.label.Category
import org.tensorflow.lite.task.audio.classifier.AudioClassifier
import java.util.*
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

class HomeFragment : Fragment() {

    // --- We make these static so the receiver can access them ---
    companion object {
        var countdownTimer: CountDownTimer? = null
        var isAlertActive = false
        const val NOTIFICATION_ID = 123
        private const val CANCEL_ACTION = "com.example.women_security_app.CANCEL_ALERT"
    }

    // --- Constants ---
    private val SMS_PERMISSION_CODE = 101
    private val AUDIO_PERMISSION_CODE = 102
    private val NOTIFICATION_PERMISSION_CODE = 103
    private val NOTIFICATION_CHANNEL_ID = "guardian_alert_channel"


    // --- UI Views ---
    private lateinit var guardianStatusIcon: ImageView
    private lateinit var guardianSwitch: SwitchMaterial

    // --- AI and Audio Processing ---
    private var audioClassifier: AudioClassifier? = null
    private var audioRecord: AudioRecord? = null
    private var classificationInterval = 500L
    private lateinit var executor: ScheduledThreadPoolExecutor
    private val distressKeywords = listOf("Speech", "Screaming", "Crying, sobbing", "Yell")

    // --- Modern way to handle Speech Recognition result ---
    private val speechRecognitionLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val data = result.data
            val spokenText = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            if (!spokenText.isNullOrEmpty()) {
                sendSmsToFirebaseContacts(spokenText[0], "")
            }
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
        val view = inflater.inflate(R.layout.fragment_home, container, false)
        view.isFocusableInTouchMode = true
        view.requestFocus()
        view.setOnKeyListener { _, keyCode, _ ->
            if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
                if (isSmsPermissionGranted()) record() else requestSmsPermission()
                return@setOnKeyListener true
            }
            false
        }
        return view
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        requestSmsPermission()

        guardianStatusIcon = view.findViewById(R.id.guardian_status_icon)
        guardianSwitch = view.findViewById(R.id.guardian_mode_switch)

        val sosButton: Button = view.findViewById(R.id.sos_button)
        sosButton.setOnClickListener {
            val intent = Intent(activity, autocapture::class.java)
            startActivity(intent)
        }

        guardianSwitch.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked) {
                if (isAudioPermissionGranted()) startGuardianMode() else requestAudioPermission()
            } else {
                stopGuardianMode()
            }
        }
    }

    private fun startGuardianMode() {
        if (!isNotificationPermissionGranted()) {
            requestNotificationPermission()
            guardianSwitch.isChecked = false
            return
        }
        guardianSwitch.isChecked = true
        guardianStatusIcon.setColorFilter(ContextCompat.getColor(requireContext(), R.color.purple_500))
        Toast.makeText(requireContext(), "Guardian Mode ON", Toast.LENGTH_SHORT).show()

        val modelName = "yamnet.tflite"
        try {
            audioClassifier = AudioClassifier.createFromFile(requireContext(), modelName)
            val tensor = audioClassifier?.createInputTensorAudio()
            audioRecord = audioClassifier?.createAudioRecord()
            audioRecord?.startRecording()
            executor = ScheduledThreadPoolExecutor(1)
            executor.scheduleAtFixedRate({ classifyAudio(tensor) }, 0, classificationInterval, TimeUnit.MILLISECONDS)
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Error loading AI model.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun classifyAudio(tensor: TensorAudio?) {
        tensor?.load(audioRecord)
        val output: List<Category>? = audioClassifier?.classify(tensor)?.get(0)?.categories

        output?.let { categories ->
            for (category in categories) {
                if (distressKeywords.contains(category.label) && category.score > 0.5 && !isAlertActive) {
                    isAlertActive = true
                    Handler(Looper.getMainLooper()).post {
                        triggerCountdownAlert()
                    }
                }
            }
        }
    }

    private fun triggerCountdownAlert() {
        createNotificationChannel()

        val cancelIntent = Intent(requireContext(), AlertCancelReceiver::class.java).apply { action = CANCEL_ACTION }
        val cancelPendingIntent = PendingIntent.getBroadcast(requireContext(), 0, cancelIntent, PendingIntent.FLAG_IMMUTABLE)
        val notificationManager = requireContext().getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        countdownTimer = object : CountDownTimer(16000, 1000) {
            override fun onTick(millisUntilFinished: Long) {
                val secondsLeft = millisUntilFinished / 1000
                val notification = NotificationCompat.Builder(requireContext(), NOTIFICATION_CHANNEL_ID)
                    .setContentTitle("Distress Sound Detected!")
                    .setContentText("Sending alert in $secondsLeft seconds...")
                    .setSmallIcon(R.drawable.ic_auto_awesome_24)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .addAction(0, "CANCEL", cancelPendingIntent)
                    .setOngoing(true)
                    .build()
                notificationManager.notify(NOTIFICATION_ID, notification)
            }

            override fun onFinish() {
                notificationManager.cancel(NOTIFICATION_ID)
                getLocationAndSendAlert()
                isAlertActive = false
            }
        }.start()
    }

    private fun getLocationAndSendAlert() {
        if (ActivityCompat.checkSelfPermission(requireContext(), Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            sendSmsToFirebaseContacts("Distress sound detected! Could not access location.", "")
            return
        }

        val fusedLocationProviderClient = LocationServices.getFusedLocationProviderClient(requireActivity())
        fusedLocationProviderClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, CancellationTokenSource().token)
            .addOnSuccessListener { location ->
                val address = location?.let {
                    try {
                        val geocoder = Geocoder(requireContext(), Locale.getDefault())
                        geocoder.getFromLocation(it.latitude, it.longitude, 1)?.firstOrNull()?.getAddressLine(0)
                    } catch (e: Exception) {
                        "Lat: ${it.latitude}, Lon: ${it.longitude}"
                    }
                } ?: "Could not fetch location."
                sendSmsToFirebaseContacts("Distress sound detected! This is an automated alert.", address)
            }
            .addOnFailureListener {
                sendSmsToFirebaseContacts("Distress sound detected! Failed to get location.", "")
            }
    }

    private fun sendSmsToFirebaseContacts(message: String, location: String) {
        val fullMessage = if (location.isNotBlank()) {
            "EMERGENCY! $message My current location is: $location"
        } else {
            message // For voice-to-text which doesn't include location
        }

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
                    showToast("Alert triggered, but no emergency contacts are saved.")
                    return
                }
                for (contactSnapshot in snapshot.children) {
                    val contact = contactSnapshot.getValue(Contact::class.java)
                    contact?.number?.let {
                        try {
                            val smsManager = requireContext().getSystemService(SmsManager::class.java)
                            smsManager.sendTextMessage(it, null, fullMessage, null, null)
                            smsSent = true
                        } catch (e: Exception) {
                            // Handle error
                        }
                    }
                }
                if (smsSent) {
                    showToast("Alert SMS sent!")
                }
            }
            override fun onCancelled(error: DatabaseError) {
                showToast("Could not access contacts to send alert.")
            }
        })
    }

    private fun showToast(message: String) {
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show()
        }
    }

    private fun stopGuardianMode() {
        guardianSwitch.isChecked = false
        guardianStatusIcon.setColorFilter(Color.GRAY)
        Toast.makeText(requireContext(), "Guardian Mode OFF", Toast.LENGTH_SHORT).show()
        if (this::executor.isInitialized) executor.shutdownNow()
        audioRecord?.stop()
        audioRecord = null
        audioClassifier = null
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val name = "Guardian Mode Alerts"
            val descriptionText = "Notifications for when a distress sound is detected"
            val importance = NotificationManager.IMPORTANCE_HIGH
            val channel = NotificationChannel(NOTIFICATION_CHANNEL_ID, name, importance).apply {
                description = descriptionText
            }
            val notificationManager: NotificationManager = requireContext().getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.createNotificationChannel(channel)
        }
    }

    // --- Permissions and other boilerplate code ---
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        when (requestCode) {
            AUDIO_PERMISSION_CODE -> if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) startGuardianMode() else {
                Toast.makeText(requireContext(), "Microphone permission is required for Guardian Mode.", Toast.LENGTH_LONG).show()
                guardianSwitch.isChecked = false
            }
            NOTIFICATION_PERMISSION_CODE -> if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                // Now that we have notification permission, the user can try turning on the switch again.
            } else {
                Toast.makeText(requireContext(), "Notification permission is required to see alerts.", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun isAudioPermissionGranted(): Boolean = ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    private fun requestAudioPermission() = ActivityCompat.requestPermissions(requireActivity(), arrayOf(Manifest.permission.RECORD_AUDIO), AUDIO_PERMISSION_CODE)
    private fun isNotificationPermissionGranted(): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED else true
    private fun requestNotificationPermission() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) ActivityCompat.requestPermissions(requireActivity(), arrayOf(Manifest.permission.POST_NOTIFICATIONS), NOTIFICATION_PERMISSION_CODE) else Unit
    private fun isSmsPermissionGranted(): Boolean = ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED
    private fun requestSmsPermission() = ActivityCompat.requestPermissions(requireActivity(),arrayOf(Manifest.permission.SEND_SMS), SMS_PERMISSION_CODE)

    private fun record() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak to text")
        }
        try {
            speechRecognitionLauncher.launch(intent)
        } catch (e: Exception) {
            Toast.makeText(requireContext(), e.message, Toast.LENGTH_SHORT).show()
        }
    }
}