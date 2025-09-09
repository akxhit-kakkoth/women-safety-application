package com.example.women_security_app

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.fragment.app.Fragment
import com.android.volley.Request
import com.android.volley.toolbox.JsonObjectRequest
import com.android.volley.toolbox.Volley
import org.json.JSONObject

// Data class to hold our parsed route information
data class RouteInfo(val summary: String, val distance: String, val duration: String, val distanceValue: Int)

class SafeRouteFragment : Fragment() {

    private lateinit var sourceEditText: EditText
    private lateinit var destEditText: EditText
    private lateinit var routesListView: ListView
    private lateinit var searchButton: Button

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.fragment_safe_route, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        sourceEditText = view.findViewById(R.id.source)
        destEditText = view.findViewById(R.id.desti)
        searchButton = view.findViewById(R.id.btnsearch)
        routesListView = view.findViewById(R.id.routes_list_view)

        searchButton.setOnClickListener {
            val source = sourceEditText.text.toString().trim()
            val destination = destEditText.text.toString().trim()

            if (source.isNotEmpty() && destination.isNotEmpty()) {
                fetchRoutes(source, destination)
            } else {
                Toast.makeText(requireContext(), "Please enter source and destination", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun fetchRoutes(source: String, destination: String) {
        val apiKey = getString(R.string.map_key)
        val url = "https://maps.googleapis.com/maps/api/directions/json?origin=$source&destination=$destination&alternatives=true&key=$apiKey"

        val queue = Volley.newRequestQueue(requireContext())
        val jsonObjectRequest = JsonObjectRequest(Request.Method.GET, url, null,
            { response ->
                val routes = parseRoutes(response)
                // Sort routes by distance (shortest first)
                val sortedRoutes = routes.sortedBy { it.distanceValue }
                displayRoutes(sortedRoutes)
            },
            { error ->
                Toast.makeText(requireContext(), "Failed to fetch routes: ${error.message}", Toast.LENGTH_LONG).show()
            }
        )
        queue.add(jsonObjectRequest)
    }

    private fun parseRoutes(response: JSONObject): List<RouteInfo> {
        val routeList = mutableListOf<RouteInfo>()
        val routesArray = response.getJSONArray("routes")

        for (i in 0 until routesArray.length()) {
            val route = routesArray.getJSONObject(i)
            val summary = route.getString("summary")
            val leg = route.getJSONArray("legs").getJSONObject(0)
            val distance = leg.getJSONObject("distance").getString("text")
            val distanceValue = leg.getJSONObject("distance").getInt("value") // For sorting
            val duration = leg.getJSONObject("duration").getString("text")
            routeList.add(RouteInfo(summary, distance, duration, distanceValue))
        }
        return routeList
    }

    private fun displayRoutes(routes: List<RouteInfo>) {
        if (isAdded) { // Ensure fragment is still attached
            val adapter = RouteAdapter(requireContext(), routes)
            routesListView.adapter = adapter
            routesListView.setOnItemClickListener { _, _, _, _ ->
                openGoogleMaps(sourceEditText.text.toString(), destEditText.text.toString())
            }
        }
    }

    private fun openGoogleMaps(source: String, destination: String) {
        try {
            val uri = Uri.parse("https://www.google.co.in/maps/dir/$source/$destination")
            val intent = Intent(Intent.ACTION_VIEW, uri)
            intent.setPackage("com.google.android.apps.maps")
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            val uri = Uri.parse("https://www.google.co.in/maps/dir/$source/$destination")
            val intent = Intent(Intent.ACTION_VIEW, uri)
            startActivity(intent)
        }
    }

    // Custom Adapter to display our RouteInfo in the ListView
    class RouteAdapter(context: Context, private val routes: List<RouteInfo>) :
        ArrayAdapter<RouteInfo>(context, R.layout.route_item, routes) {

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            var view = convertView
            if (view == null) {
                view = LayoutInflater.from(context).inflate(R.layout.route_item, parent, false)
            }

            val route = routes[position]
            val summaryTextView = view!!.findViewById<TextView>(R.id.route_summary)
            val detailsTextView = view.findViewById<TextView>(R.id.route_details)

            summaryTextView.text = "Route ${position + 1}: via ${route.summary}"
            detailsTextView.text = "Distance: ${route.distance}, Duration: ${route.duration}"

            return view
        }
    }
}