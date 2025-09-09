package com.example.women_security_app

import androidx.appcompat.app.AppCompatActivity
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.Toast
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.*

class ProfileActivity : AppCompatActivity() {

    private lateinit var nameEditText: EditText
    private lateinit var numberEditText: EditText
    private lateinit var updateButton: Button

    private lateinit var auth: FirebaseAuth
    private lateinit var databaseReference: DatabaseReference

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_profile)

        nameEditText = findViewById(R.id.profile_name)
        numberEditText = findViewById(R.id.profile_number)
        updateButton = findViewById(R.id.btn_update_profile)

        auth = FirebaseAuth.getInstance()
        val currentUser = auth.currentUser

        if (currentUser == null) {
            // No user is signed in, so close this activity
            finish()
            return
        }

        databaseReference = FirebaseDatabase.getInstance().reference.child("User").child(currentUser.uid)

        // Load existing data
        loadUserData()

        updateButton.setOnClickListener {
            updateUserNumber()
        }
    }

    private fun loadUserData() {
        databaseReference.addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val name = snapshot.child("name").getValue(String::class.java)
                val number = snapshot.child("number").getValue(String::class.java)

                nameEditText.setText(name)
                numberEditText.setText(number)
            }

            override fun onCancelled(error: DatabaseError) {
                Toast.makeText(this@ProfileActivity, "Failed to load data.", Toast.LENGTH_SHORT).show()
            }
        })
    }

    private fun updateUserNumber() {
        val newNumber = numberEditText.text.toString().trim()
        if (newNumber.length < 10) { // Changed to allow for country codes if needed, but checks for at least 10 digits
            numberEditText.error = "Please enter a valid mobile number"
            return
        }

        databaseReference.child("number").setValue(newNumber)
            .addOnCompleteListener { task ->
                if (task.isSuccessful) {
                    Toast.makeText(this, "Number updated successfully!", Toast.LENGTH_SHORT).show()
                    // *** THIS IS THE FIX ***
                    // Reload the data to show the updated number
                    loadUserData()
                } else {
                    Toast.makeText(this, "Failed to update number.", Toast.LENGTH_SHORT).show()
                }
            }
    }
}