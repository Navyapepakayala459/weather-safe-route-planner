package com.example.weathersafe;

import androidx.appcompat.app.AppCompatActivity;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import com.google.android.gms.maps.CameraUpdateFactory;
import com.google.android.gms.maps.GoogleMap;
import com.google.android.gms.maps.OnMapReadyCallback;
import com.google.android.gms.maps.SupportMapFragment;
import com.google.android.gms.maps.model.LatLng;
import com.google.android.gms.maps.model.Marker;
import com.google.android.gms.maps.model.MarkerOptions;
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
import java.util.List;

public class MainActivity extends AppCompatActivity implements OnMapReadyCallback {

    private EditText sourceEditText, destinationEditText;
    private Button routeButton, btnWeatherRoute, btnFastestRoute, btnTrafficRoute;
    private LinearLayout routeOptionsLayout;
    private GoogleMap googleMap;

    private final OkHttpClient client = new OkHttpClient();

    private final List<RouteInfo> allRoutes = new ArrayList<>();
    private final List<Marker> weatherMarkers = new ArrayList<>();
    private final List<Marker> placeMarkers = new ArrayList<>();

    private int pendingWeatherCalls = 0;

    // ---------------- ROUTE MODEL ----------------
    static class RouteInfo {
        List<LatLng> path;
        int weatherRisk = 0;
        int duration = Integer.MAX_VALUE;
        int trafficDuration = Integer.MAX_VALUE;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        // Initialize Places API
        // Initialize Places API





        SupportMapFragment mapFragment =
                (SupportMapFragment) getSupportFragmentManager()
                        .findFragmentById(R.id.map);
        if (mapFragment != null) mapFragment.getMapAsync(this);

        sourceEditText = findViewById(R.id.sourceEditText);
        destinationEditText = findViewById(R.id.destinationEditText);
        routeButton = findViewById(R.id.routeButton);

        routeOptionsLayout = findViewById(R.id.routeOptionsLayout);
        btnWeatherRoute = findViewById(R.id.btnWeatherRoute);
        btnFastestRoute = findViewById(R.id.btnFastestRoute);
        btnTrafficRoute = findViewById(R.id.btnTrafficRoute);

        routeButton.setOnClickListener(v -> {
            String source = sourceEditText.getText().toString().trim();
            String dest = destinationEditText.getText().toString().trim();

            if (source.isEmpty() || dest.isEmpty()) {
                Toast.makeText(this, "Enter source and destination", Toast.LENGTH_SHORT).show();
                return;
            }

            analyzeRoutes(source, dest);
        });

        btnWeatherRoute.setOnClickListener(v -> {
            highlight(btnWeatherRoute);
            showSelectedRoute(getWeatherSafeRoute());
        });

        btnFastestRoute.setOnClickListener(v -> {
            highlight(btnFastestRoute);
            showSelectedRoute(getFastestRoute());
        });

        btnTrafficRoute.setOnClickListener(v -> {
            highlight(btnTrafficRoute);
            showSelectedRoute(getLeastTrafficRoute());
        });
    }

    @Override
    public void onMapReady(GoogleMap map) {
        googleMap = map;
        googleMap.moveCamera(CameraUpdateFactory.newLatLngZoom(
                new LatLng(20.5937, 78.9629), 5f));
    }

    // ---------------- ROUTE ANALYSIS ----------------
    private void analyzeRoutes(String source, String destination) {

        googleMap.clear();
        allRoutes.clear();
        pendingWeatherCalls = 0;
        routeOptionsLayout.setVisibility(View.GONE);

        String url = "https://maps.googleapis.com/maps/api/directions/json"
                + "?origin=" + source
                + "&destination=" + destination
                + "&alternatives=true"
                + "&departure_time=now"
                + "&traffic_model=best_guess"
                + "&key=YOUR_GOOGLE_MAPS_API_KEY";

        client.newCall(new Request.Builder().url(url).build())
                .enqueue(new Callback() {

                    @Override public void onFailure(Call call, IOException e) {}

                    @Override
                    public void onResponse(Call call, Response response) throws IOException {
                        if (!response.isSuccessful()) return;

                        JsonArray routes = JsonParser.parseString(
                                        response.body().string())
                                .getAsJsonObject()
                                .getAsJsonArray("routes");

                        for (int i = 0; i < routes.size(); i++) {

                            JsonObject route = routes.get(i).getAsJsonObject();
                            RouteInfo info = new RouteInfo();

                            String points = route
                                    .getAsJsonObject("overview_polyline")
                                    .get("points").getAsString();
                            info.path = decodePoly(points);

                            JsonObject leg = route.getAsJsonArray("legs")
                                    .get(0).getAsJsonObject();

                            info.duration = leg.getAsJsonObject("duration")
                                    .get("value").getAsInt();

                            if (leg.has("duration_in_traffic")) {
                                info.trafficDuration = leg
                                        .getAsJsonObject("duration_in_traffic")
                                        .get("value").getAsInt();
                            }

                            allRoutes.add(info);
                            calculateWeatherRisk(info);
                        }

                        runOnUiThread(() ->
                                routeOptionsLayout.setVisibility(View.VISIBLE));
                    }
                });
    }

    // ---------------- WEATHER RISK ----------------
    private void calculateWeatherRisk(RouteInfo route) {

        int step = Math.max(1, route.path.size() / 5);
        pendingWeatherCalls += (route.path.size() / step);

        for (int i = 0; i < route.path.size(); i += step) {
            LatLng p = route.path.get(i);
            fetchWeatherRisk(p.latitude, p.longitude, route);
        }
    }

    private void fetchWeatherRisk(double lat, double lon, RouteInfo route) {

        String url = "https://api.weatherapi.com/v1/current.json"
                + "?key=" + getString(R.string.weatherapi_api_key)
                + "&q=" + lat + "," + lon;

        client.newCall(new Request.Builder().url(url).build())
                .enqueue(new Callback() {

                    @Override public void onFailure(Call call, IOException e) {}

                    @Override
                    public void onResponse(Call call, Response response) throws IOException {
                        if (!response.isSuccessful()) return;

                        JsonObject current = JsonParser.parseString(
                                        response.body().string())
                                .getAsJsonObject()
                                .getAsJsonObject("current");

                        String condition = current.getAsJsonObject("condition")
                                .get("text").getAsString().toLowerCase();

                        double temp = current.get("temp_c").getAsDouble();
                        double wind = current.get("wind_kph").getAsDouble();

                        if (condition.contains("rain") || condition.contains("storm"))
                            route.weatherRisk += 5;
                        if (wind > 40) route.weatherRisk += 3;
                        if (temp > 40) route.weatherRisk += 2;

                        pendingWeatherCalls--;

                        if (pendingWeatherCalls == 0) {
                            runOnUiThread(() ->
                                    Toast.makeText(MainActivity.this,
                                            "Route analysis completed. Select a route below.",
                                            Toast.LENGTH_SHORT).show());
                        }
                    }
                });
    }

    // ---------------- ROUTE SELECTION ----------------
    private RouteInfo getWeatherSafeRoute() {
        RouteInfo best = null;
        for (RouteInfo r : allRoutes)
            if (best == null || r.weatherRisk < best.weatherRisk) best = r;
        return best;
    }

    private RouteInfo getFastestRoute() {
        RouteInfo best = null;
        for (RouteInfo r : allRoutes)
            if (best == null || r.duration < best.duration) best = r;
        return best;
    }

    private RouteInfo getLeastTrafficRoute() {
        RouteInfo best = null;
        for (RouteInfo r : allRoutes)
            if (best == null || r.trafficDuration < best.trafficDuration) best = r;
        return best;
    }

    // ---------------- DISPLAY ----------------
    private void showSelectedRoute(RouteInfo route) {
        if (route == null) return;

        googleMap.clear();
        clearMarkers();

        googleMap.addPolyline(new PolylineOptions()
                .addAll(route.path)
                .color(0xFF2E7D32)
                .width(12));

        googleMap.addMarker(new MarkerOptions()
                .position(route.path.get(0))
                .title("Source"));

        googleMap.addMarker(new MarkerOptions()
                .position(route.path.get(route.path.size() - 1))
                .title("Destination"));

        googleMap.animateCamera(
                CameraUpdateFactory.newLatLngZoom(route.path.get(0), 7f));

        showWeatherMarkers(route.path);
        showPlacesAlongRoute(route.path);
    }

    private void highlight(Button selected) {
        btnWeatherRoute.setEnabled(true);
        btnFastestRoute.setEnabled(true);
        btnTrafficRoute.setEnabled(true);
        selected.setEnabled(false);
    }

    private void clearMarkers() {
        for (Marker m : weatherMarkers) m.remove();
        for (Marker m : placeMarkers) m.remove();
        weatherMarkers.clear();
        placeMarkers.clear();
    }

    // ---------------- WEATHER MARKERS ----------------
    private void showWeatherMarkers(List<LatLng> path) {
        int step = Math.max(1, path.size() / 5);
        for (int i = 0; i < path.size(); i += step) {
            LatLng p = path.get(i);
            fetchWeatherMarker(p.latitude, p.longitude);
        }
    }

    private void fetchWeatherMarker(double lat, double lon) {

        String url = "https://api.weatherapi.com/v1/current.json"
                + "?key=" + getString(R.string.weatherapi_api_key)
                + "&q=" + lat + "," + lon;

        client.newCall(new Request.Builder().url(url).build())
                .enqueue(new Callback() {

                    @Override public void onFailure(Call call, IOException e) {}

                    @Override
                    public void onResponse(Call call, Response response) throws IOException {
                        if (!response.isSuccessful()) return;

                        JsonObject current = JsonParser.parseString(
                                        response.body().string())
                                .getAsJsonObject()
                                .getAsJsonObject("current");

                        double temp = current.get("temp_c").getAsDouble();
                        String cond = current.getAsJsonObject("condition")
                                .get("text").getAsString();

                        runOnUiThread(() -> weatherMarkers.add(
                                googleMap.addMarker(new MarkerOptions()
                                        .position(new LatLng(lat, lon))
                                        .title("Weather")
                                        .snippet(temp + "°C | " + cond))
                        ));
                    }
                });
    }

    // ---------------- PLACES ----------------
    private void showPlacesAlongRoute(List<LatLng> path) {
        int step = Math.max(1, path.size() / 5);
        for (int i = 0; i < path.size(); i += step) {
            LatLng p = path.get(i);
            fetchCityFromLatLng(p.latitude, p.longitude);

        }
    }

    private void fetchNearbyPlaces(double lat, double lon)

    {

        String url = "https://maps.googleapis.com/maps/api/place/nearbysearch/json"
                + "?location=" + lat + "," + lon
                + "&radius=1500"
                + "&type=locality"
                + "&key=YOUR_GOOGLE_MAPS_API_KEY";

        client.newCall(new Request.Builder().url(url).build())
                .enqueue(new Callback() {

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

                                JsonObject loc = results.get(i)
                                        .getAsJsonObject()
                                        .get("geometry").getAsJsonObject()
                                        .get("location").getAsJsonObject();

                                placeMarkers.add(
                                        googleMap.addMarker(new MarkerOptions()
                                                .position(new LatLng(
                                                        loc.get("lat").getAsDouble(),
                                                        loc.get("lng").getAsDouble()))
                                                .title("Town / Village")
                                        )
                                );
                            }
                        });
                    }
                });
    }
    private void fetchCityFromLatLng(double lat, double lon) {

        String apiKey = getString(R.string.google_maps_api_key);

        String url = "https://maps.googleapis.com/maps/api/geocode/json"
                + "?latlng=" + lat + "," + lon
                + "&key=" + apiKey;

        Request request = new Request.Builder().url(url).build();

        client.newCall(request).enqueue(new Callback() {

            @Override public void onFailure(Call call, IOException e) {}

            @Override
            public void onResponse(Call call, Response response) throws IOException {

                if (!response.isSuccessful()) return;

                JsonObject json = JsonParser.parseString(
                        response.body().string()).getAsJsonObject();

                JsonArray results = json.getAsJsonArray("results");
                if (results.size() == 0) return;

                JsonObject first = results.get(0).getAsJsonObject();

                // ✅ city center location
                JsonObject location = first
                        .getAsJsonObject("geometry")
                        .getAsJsonObject("location");

                double cityLat = location.get("lat").getAsDouble();
                double cityLng = location.get("lng").getAsDouble();

                String cityName = "City";
                JsonArray components = first.getAsJsonArray("address_components");

                for (int i = 0; i < components.size(); i++) {
                    JsonObject comp = components.get(i).getAsJsonObject();
                    JsonArray types = comp.getAsJsonArray("types");

                    for (int j = 0; j < types.size(); j++) {
                        String t = types.get(j).getAsString();
                        if (t.equals("locality") || t.equals("administrative_area_level_2")) {
                            cityName = comp.get("long_name").getAsString();
                            break;
                        }
                    }
                }

                final String finalCityName = cityName;
                final LatLng cityLatLng = new LatLng(cityLat, cityLng);

                runOnUiThread(() -> {
                    googleMap.addMarker(new MarkerOptions()
                            .position(cityLatLng)
                            .title(finalCityName)
                            .snippet("City Center"));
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

            shift = 0; result = 0;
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
