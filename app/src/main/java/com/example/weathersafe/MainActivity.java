package com.example.weathersafe;

import androidx.appcompat.app.AppCompatActivity;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Toast;

import com.google.android.gms.maps.CameraUpdateFactory;
import com.google.android.gms.maps.GoogleMap;
import com.google.android.gms.maps.OnMapReadyCallback;
import com.google.android.gms.maps.SupportMapFragment;
import com.google.android.gms.maps.model.LatLng;
import com.google.android.gms.maps.model.Marker;
import com.google.android.gms.maps.model.MarkerOptions;
import com.google.android.gms.maps.model.Polyline;
import com.google.android.gms.maps.model.PolylineOptions;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class MainActivity extends AppCompatActivity implements OnMapReadyCallback {

    private EditText sourceEditText, destinationEditText;
    private Button routeButton;
    private GoogleMap googleMap;

    private final OkHttpClient client = new OkHttpClient();

    private final List<Polyline> allRoutes = new ArrayList<>();
    private final Map<Polyline, Integer> routeRisk = new HashMap<>();
    private final List<Marker> weatherMarkers = new ArrayList<>();
    private final List<Marker> placeMarkers = new ArrayList<>();

    private Polyline safestRoute;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        SupportMapFragment mapFragment =
                (SupportMapFragment) getSupportFragmentManager()
                        .findFragmentById(R.id.map);

        if (mapFragment != null) {
            mapFragment.getMapAsync(this);
        }

        sourceEditText = findViewById(R.id.sourceEditText);
        destinationEditText = findViewById(R.id.destinationEditText);
        routeButton = findViewById(R.id.routeButton);

        routeButton.setOnClickListener(v -> {
            String source = sourceEditText.getText().toString().trim();
            String destination = destinationEditText.getText().toString().trim();

            if (source.isEmpty() || destination.isEmpty()) {
                Toast.makeText(this, "Enter source and destination", Toast.LENGTH_SHORT).show();
                return;
            }

            drawRoutes(source, destination);
        });
    }

    @Override
    public void onMapReady(GoogleMap map) {
        googleMap = map;
        googleMap.moveCamera(CameraUpdateFactory.newLatLngZoom(
                new LatLng(20.5937, 78.9629), 5f));
    }

    // ---------------- ROUTES ----------------
    private void drawRoutes(String source, String destination) {

        googleMap.clear();
        allRoutes.clear();
        routeRisk.clear();
        weatherMarkers.clear();
        placeMarkers.clear();
        safestRoute = null;

        String apiKey = "AIzaSyCq4MqVnl3ZdgFZedt-PYtLz0Hf5GoA-sA";

        String url = "https://maps.googleapis.com/maps/api/directions/json"
                + "?origin=" + source
                + "&destination=" + destination
                + "&alternatives=true"
                + "&key=" + apiKey;

        Request request = new Request.Builder().url(url).build();

        client.newCall(request).enqueue(new Callback() {

            @Override
            public void onFailure(Call call, IOException e) {
                runOnUiThread(() ->
                        Toast.makeText(MainActivity.this,
                                "Route API failed", Toast.LENGTH_SHORT).show());
            }

            @Override
            public void onResponse(Call call, Response response) throws IOException {

                if (!response.isSuccessful()) return;

                JsonArray routes = JsonParser.parseString(
                                response.body().string())
                        .getAsJsonObject()
                        .getAsJsonArray("routes");

                for (int i = 0; i < routes.size(); i++) {

                    JsonObject route = routes.get(i).getAsJsonObject();
                    String points = route.getAsJsonObject("overview_polyline")
                            .get("points").getAsString();

                    List<LatLng> path = decodePoly(points);

                    runOnUiThread(() -> drawRoute(path));
                }
            }
        });
    }

    private void drawRoute(List<LatLng> path) {

        Polyline polyline = googleMap.addPolyline(
                new PolylineOptions()
                        .addAll(path)
                        .color(0xFF1E88E5) // BLUE for normal routes
                        .width(6)
        );

        allRoutes.add(polyline);
        routeRisk.put(polyline, 0);

        googleMap.addMarker(new MarkerOptions().position(path.get(0)).title("Source"));
        googleMap.addMarker(new MarkerOptions().position(path.get(path.size() - 1)).title("Destination"));

        googleMap.animateCamera(CameraUpdateFactory.newLatLngZoom(path.get(0), 7f));

        calculateRisk(path, polyline);
    }

    // ---------------- WEATHER RISK ----------------
    private void calculateRisk(List<LatLng> path, Polyline polyline) {

        int samplePoints = 5;
        int step = Math.max(1, path.size() / samplePoints);

        for (int i = 0; i < path.size(); i += step) {
            LatLng p = path.get(i);
            fetchWeatherRisk(p.latitude, p.longitude, polyline);
        }
    }

    private void fetchWeatherRisk(double lat, double lon, Polyline polyline) {

        String apiKey = getString(R.string.weather_api_key);

        String url = "https://api.openweathermap.org/data/2.5/weather"
                + "?lat=" + lat
                + "&lon=" + lon
                + "&units=metric"
                + "&appid=" + apiKey;

        Request request = new Request.Builder().url(url).build();

        client.newCall(request).enqueue(new Callback() {

            @Override public void onFailure(Call call, IOException e) {}

            @Override
            public void onResponse(Call call, Response response) throws IOException {

                if (!response.isSuccessful()) return;

                JsonObject json = JsonParser.parseString(
                        response.body().string()).getAsJsonObject();

                double temp = json.getAsJsonObject("main").get("temp").getAsDouble();
                double wind = json.getAsJsonObject("wind").get("speed").getAsDouble();
                String condition = json.getAsJsonArray("weather")
                        .get(0).getAsJsonObject().get("main").getAsString();

                int risk = routeRisk.get(polyline);

                if (condition.equalsIgnoreCase("Rain")
                        || condition.equalsIgnoreCase("Thunderstorm")) risk += 5;
                if (wind > 15) risk += 3;
                if (temp > 40) risk += 2;

                routeRisk.put(polyline, risk);

                runOnUiThread(() -> updateSafestRoute());
            }
        });
    }

    // ---------------- SAFEST ROUTE ----------------
    private void updateSafestRoute() {

        int minRisk = Integer.MAX_VALUE;
        Polyline best = null;

        for (Polyline p : allRoutes) {
            int r = routeRisk.get(p);
            if (r < minRisk) {
                minRisk = r;
                best = p;
            }
        }

        if (best == null || best == safestRoute) return;

        safestRoute = best;

        // Reset all routes
        for (Polyline p : allRoutes) {
            p.setColor(0xFF1E88E5); // BLUE
            p.setWidth(6);
        }

        // Highlight safest
        safestRoute.setColor(0xFF2E7D32); // GREEN
        safestRoute.setWidth(12);

        // Remove old weather markers
        for (Marker m : weatherMarkers) m.remove();
        weatherMarkers.clear();

        // Remove old place markers
        for (Marker m : placeMarkers) m.remove();
        placeMarkers.clear();

        // Show weather only on safest route
        showWeatherMarkers(safestRoute.getPoints());

        // ✅ SHOW PLACES (Restaurants, Gas Stations, Hospitals) along safest route
        showPlacesAlongRoute(safestRoute.getPoints());
    }

    private void showWeatherMarkers(List<LatLng> path) {

        int samplePoints = 5;
        int step = Math.max(1, path.size() / samplePoints);

        for (int i = 0; i < path.size(); i += step) {
            LatLng p = path.get(i);
            fetchWeatherMarker(p.latitude, p.longitude);
        }
    }

    private void fetchWeatherMarker(double lat, double lon) {

        String apiKey = getString(R.string.weather_api_key);

        String url = "https://api.openweathermap.org/data/2.5/weather"
                + "?lat=" + lat
                + "&lon=" + lon
                + "&units=metric"
                + "&appid=" + apiKey;

        Request request = new Request.Builder().url(url).build();

        client.newCall(request).enqueue(new Callback() {

            @Override public void onFailure(Call call, IOException e) {}

            @Override
            public void onResponse(Call call, Response response) throws IOException {

                if (!response.isSuccessful()) return;

                JsonObject json = JsonParser.parseString(
                        response.body().string()).getAsJsonObject();

                double temp = json.getAsJsonObject("main").get("temp").getAsDouble();
                String condition = json.getAsJsonArray("weather")
                        .get(0).getAsJsonObject().get("main").getAsString();

                runOnUiThread(() -> {
                    Marker m = googleMap.addMarker(
                            new MarkerOptions()
                                    .position(new LatLng(lat, lon))
                                    .title("Weather")
                                    .snippet(temp + "°C | " + condition)
                    );
                    weatherMarkers.add(m);
                });
            }
        });
    }

    // ---------------- PLACES API ----------------
    private void showPlacesAlongRoute(List<LatLng> path) {

        int samplePoints = 5;
        int step = Math.max(1, path.size() / samplePoints);

        for (int i = 0; i < path.size(); i += step) {
            LatLng p = path.get(i);
            fetchNearbyPlaces(p.latitude, p.longitude);
        }
    }

    private void fetchNearbyPlaces(double lat, double lon) {

        String apiKey = "YOUR_GOOGLE_MAPS_API_KEY";
        // Example types: restaurant, gas_station, hospital
        String types = "restaurant|gas_station|hospital";

        String url = "https://maps.googleapis.com/maps/api/place/nearbysearch/json"
                + "?location=" + lat + "," + lon
                + "&radius=1000"
                + "&types=" + types
                + "&key=" + apiKey;

        Request request = new Request.Builder().url(url).build();

        client.newCall(request).enqueue(new Callback() {

            @Override public void onFailure(Call call, IOException e) {}

            @Override
            public void onResponse(Call call, Response response) throws IOException {

                if (!response.isSuccessful()) return;

                JsonArray results = JsonParser.parseString(
                                response.body().string())
                        .getAsJsonObject()
                        .getAsJsonArray("results");

                runOnUiThread(() -> {
                    for (int i = 0; i < results.size(); i++) {
                        JsonObject place = results.get(i).getAsJsonObject();
                        JsonObject loc = place.getAsJsonObject("geometry")
                                .getAsJsonObject("location");
                        LatLng latLng = new LatLng(loc.get("lat").getAsDouble(),
                                loc.get("lng").getAsDouble());
                        String name = place.get("name").getAsString();
                        String type = place.getAsJsonArray("types")
                                .get(0).getAsString();

                        Marker marker = googleMap.addMarker(new MarkerOptions()
                                .position(latLng)
                                .title(name)
                                .snippet(type));
                        placeMarkers.add(marker);
                    }
                });
            }
        });
    }

    // ---------------- POLYLINE DECODER ----------------
    private List<LatLng> decodePoly(String encoded) {

        List<LatLng> poly = new ArrayList<>();
        int index = 0, lat = 0, lng = 0;

        while (index < encoded.length()) {

            int b, shift = 0, result = 0;
            do {
                b = encoded.charAt(index++) - 63;
                result |= (b & 0x1f) << shift;
                shift += 5;
            } while (b >= 0x20);

            lat += ((result & 1) != 0 ? ~(result >> 1) : (result >> 1));

            shift = 0;
            result = 0;
            do {
                b = encoded.charAt(index++) - 63;
                result |= (b & 0x1f) << shift;
                shift += 5;
            } while (b >= 0x20);

            lng += ((result & 1) != 0 ? ~(result >> 1) : (result >> 1));

            poly.add(new LatLng(lat / 1E5, lng / 1E5));
        }
        return poly;
    }
}