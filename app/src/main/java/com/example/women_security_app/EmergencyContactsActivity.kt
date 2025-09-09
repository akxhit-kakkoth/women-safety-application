package com.example.women_security_app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.ContactsContract
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.*

class EmergencyContactsActivity : AppCompatActivity() {

    private lateinit var contactsRecyclerView: RecyclerView
    private lateinit var addContactButton: FloatingActionButton
    private lateinit var contactAdapter: ContactAdapter
    private val contactList = mutableListOf<Contact>()

    private lateinit var auth: FirebaseAuth
    private lateinit var dbRef: DatabaseReference

    // --- New ActivityResultLauncher for Picking a Contact ---
    private val contactPickerLauncher = registerForActivityResult(ActivityResultContracts.PickContact()) { contactUri ->
        contactUri?.let {
            val cursor = contentResolver.query(it, null, null, null, null)
            if (cursor != null && cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(ContactsContract.Contacts.DISPLAY_NAME)
                val name = cursor.getString(nameIndex)

                val idIndex = cursor.getColumnIndex(ContactsContract.Contacts._ID)
                val contactId = cursor.getString(idIndex)

                var number = ""
                val phoneCursor = contentResolver.query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI, null,
                    ContactsContract.CommonDataKinds.Phone.CONTACT_ID + " = ?", arrayOf(contactId), null
                )
                if (phoneCursor != null && phoneCursor.moveToFirst()) {
                    val numberIndex = phoneCursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                    number = phoneCursor.getString(numberIndex).replace(Regex("[^0-9]"), "")
                    if (number.length > 10 && number.startsWith("91")) {
                        number = number.substring(2)
                    }
                    phoneCursor.close()
                }
                cursor.close()
                saveContactToFirebase(name, number)
            }
        }
    }

    // --- New ActivityResultLauncher for Requesting Permission ---
    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
        if (isGranted) {
            contactPickerLauncher.launch(null)
        } else {
            Toast.makeText(this, "Permission required to pick contacts.", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_emergency_contacts)

        auth = FirebaseAuth.getInstance()
        val currentUser = auth.currentUser
        if (currentUser == null) {
            finish()
            return
        }

        dbRef = FirebaseDatabase.getInstance().reference.child("User").child(currentUser.uid).child("EmergencyContacts")

        contactsRecyclerView = findViewById(R.id.contacts_recycler_view)
        addContactButton = findViewById(R.id.add_contact_button)

        setupRecyclerView()
        loadContactsFromFirebase()

        addContactButton.setOnClickListener {
            when {
                ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED -> {
                    contactPickerLauncher.launch(null)
                }
                else -> {
                    permissionLauncher.launch(Manifest.permission.READ_CONTACTS)
                }
            }
        }
    }

    private fun setupRecyclerView() {
        contactAdapter = ContactAdapter(contactList) { contact ->
            deleteContact(contact)
        }
        contactsRecyclerView.layoutManager = LinearLayoutManager(this)
        contactsRecyclerView.adapter = contactAdapter
    }

    private fun loadContactsFromFirebase() {
        dbRef.addValueEventListener(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                contactList.clear()
                for (contactSnapshot in snapshot.children) {
                    val contact = contactSnapshot.getValue(Contact::class.java)
                    contact?.let { contactList.add(it) }
                }
                contactAdapter.notifyDataSetChanged()
            }

            override fun onCancelled(error: DatabaseError) {
                Toast.makeText(this@EmergencyContactsActivity, "Failed to load contacts.", Toast.LENGTH_SHORT).show()
            }
        })
    }

    private fun deleteContact(contact: Contact) {
        dbRef.child(contact.id).removeValue().addOnCompleteListener { task ->
            if (task.isSuccessful) {
                Toast.makeText(this, "${contact.name} deleted.", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Failed to delete contact.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun saveContactToFirebase(name: String, number: String) {
        if (number.length < 10) {
            Toast.makeText(this, "Could not save contact. Invalid phone number.", Toast.LENGTH_SHORT).show()
            return
        }
        val contactId = dbRef.push().key ?: ""
        val contact = Contact(id = contactId, name = name, number = number)
        dbRef.child(contactId).setValue(contact).addOnCompleteListener { task ->
            if (task.isSuccessful) {
                Toast.makeText(this, "$name added to emergency contacts.", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Failed to add contact.", Toast.LENGTH_SHORT).show()
            }
        }
    }
}