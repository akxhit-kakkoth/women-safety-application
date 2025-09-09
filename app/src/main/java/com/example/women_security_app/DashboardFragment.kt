package com.example.women_security_app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.os.AsyncTask
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import androidx.appcompat.widget.AppCompatButton
import androidx.core.app.ActivityCompat
import androidx.fragment.app.Fragment
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationServices
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.OnMapReadyCallback
import com.google.android.gms.maps.SupportMapFragment
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.MarkerOptions
import org.json.JSONException
import org.json.JSONObject
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

class DashboardFragment : Fragment(), OnMapReadyCallback {

    private var map: GoogleMap? = null
    private lateinit var fusedLocationProviderClient: FusedLocationProviderClient
    private var lati = 0.0
    private var longi = 0.0

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        // Inflate the layout for this fragment
        return inflater.inflate(R.layout.fragment_dashboard, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val btnFind: AppCompatButton = view.findViewById(R.id.btnfind)
        val btnShow: AppCompatButton = view.findViewById(R.id.btnshow)

        // It's important to use childFragmentManager for fragments within fragments
        val mapFragment = childFragmentManager.findFragmentById(R.id.google_map) as SupportMapFragment
        mapFragment.getMapAsync(this)

        fusedLocationProviderClient = LocationServices.getFusedLocationProviderClient(requireActivity())

        if (ActivityCompat.checkSelfPermission(requireContext(), Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            getLocation()
        } else {
            // Request permission
            ActivityCompat.requestPermissions(requireActivity(), arrayOf(Manifest.permission.ACCESS_FINE_LOCATION), 44)
        }

        btnShow.setOnClickListener {
            val i = Intent(activity, showlist::class.java)
            i.putExtra("latitude", lati)
            i.putExtra("longitude", longi)
            startActivity(i)
        }

        btnFind.setOnClickListener {
            val url = "https://maps.googleapis.com/maps/api/place/nearbysearch/json" +
                    "?location=" + lati + "," + longi +
                    "&radius=5000" +
                    "&types=" + "police" +
                    "&sensor=true" +
                    "&key=" + resources.getString(R.string.map_key)
            PlaceTask().execute(url)
        }
    }

    private fun getLocation() {
        if (ActivityCompat.checkSelfPermission(
                requireContext(),
                Manifest.permission.ACCESS_FINE_LOCATION
            ) != PackageManager.PERMISSION_GRANTED && ActivityCompat.checkSelfPermission(
                requireContext(),
                Manifest.permission.ACCESS_COARSE_LOCATION
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        fusedLocationProviderClient.lastLocation.addOnSuccessListener { location: Location? ->
            if (location != null) {
                lati = location.latitude
                longi = location.longitude
                // When location is fetched, update the map
                map?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(lati, longi), 12f))
            }
        }
    }

    override fun onMapReady(googleMap: GoogleMap) {
        map = googleMap
        // After map is ready, try to get location and zoom
        getLocation()
    }

    // --- AsyncTask for fetching and parsing Google Places data ---

    private inner class PlaceTask : AsyncTask<String, Int, String>() {
        override fun doInBackground(vararg strings: String): String? {
            var data: String? = null
            try {
                data = downloadUrl(strings[0])
            } catch (e: IOException) {
                e.printStackTrace()
            }
            return data
        }

        override fun onPostExecute(s: String) {
            ParserTask().execute(s)
        }
    }

    @Throws(IOException::class)
    private fun downloadUrl(string: String): String {
        val url = URL(string)
        val connection = url.openConnection() as HttpURLConnection
        connection.connect()
        val stream = connection.inputStream
        val reader = BufferedReader(InputStreamReader(stream))
        val builder = StringBuilder()
        var line: String? = ""
        while (reader.readLine().also { line = it } != null) {
            builder.append(line)
        }
        val data = builder.toString()
        reader.close()
        return data
    }

    private inner class ParserTask : AsyncTask<String, Int, List<HashMap<String, String>>>() {
        override fun doInBackground(vararg strings: String): List<HashMap<String, String>>? {
            val jsonParser = JsonParser()
            var mapList: List<HashMap<String, String>>? = null
            try {
                val `object` = JSONObject(strings[0])
                mapList = jsonParser.parseResult(`object`)
            } catch (e: JSONException) {
                e.printStackTrace()
            }
            return mapList
        }

        override fun onPostExecute(hashMaps: List<HashMap<String, String>>?) {
            map?.clear()
            if (hashMaps != null) {
                for (i in hashMaps.indices) {
                    val hashMapList = hashMaps[i]
                    val lat = hashMapList["lat"]!!.toDouble()
                    val lng = hashMapList["lng"]!!.toDouble()
                    val name = hashMapList["name"]
                    val latLng = LatLng(lat, lng)
                    val options = MarkerOptions()
                    options.position(latLng)
                    options.title(name)
                    map?.addMarker(options)
                }
            }
        }
    }
}