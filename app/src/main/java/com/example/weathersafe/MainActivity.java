package com.example.weathersafe;

import androidx.appcompat.app.AppCompatActivity;

import android.os.Bundle;
import android.view.View;
import android.widget.AutoCompleteTextView;
import android.widget.Button;
import android.widget.LinearLayout;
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

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class MainActivity extends AppCompatActivity implements OnMapReadyCallback {

    private AutoCompleteTextView sourceEditText, destinationEditText;
    private Button routeButton;
    private Button btnWeatherRoute, btnFastestRoute, btnFuelRoute;
    private LinearLayout routeOptionsLayout;

    private GoogleMap googleMap;
    private final OkHttpClient client = new OkHttpClient();

    private final List<Polyline> allRoutes = new ArrayList<>();
    private final Map<Polyline, Integer> routeRisk = new HashMap<>();
    private final List<Marker> weatherMarkers = new ArrayList<>();
    private final List<Marker> placeMarkers = new ArrayList<>();

    private final List<RouteInfo> routeInfos = new ArrayList<>();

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

        routeOptionsLayout = findViewById(R.id.routeOptionsLayout);
        btnWeatherRoute = findViewById(R.id.btnWeatherRoute);
        btnFastestRoute = findViewById(R.id.btnFastestRoute);
        btnFuelRoute = findViewById(R.id.btnTrafficRoute);

        routeOptionsLayout.setVisibility(View.GONE);

        routeButton.setOnClickListener(v -> {
            String source = sourceEditText.getText().toString().trim();
            String destination = destinationEditText.getText().toString().trim();

            if (source.isEmpty() || destination.isEmpty()) {
                Toast.makeText(this, "Enter source and destination", Toast.LENGTH_SHORT).show();
                return;
            }

            drawRoutes(source, destination);
        });

        btnWeatherRoute.setOnClickListener(v -> showWeatherSafeRoute());
        btnFastestRoute.setOnClickListener(v -> showFastestRoute());
        btnFuelRoute.setOnClickListener(v -> showFuelEfficientRoute());
    }

    @Override
    public void onMapReady(GoogleMap map) {
        googleMap = map;
        googleMap.moveCamera(CameraUpdateFactory.newLatLngZoom(
                new LatLng(20.5937, 78.9629), 5f));
    }

    // ================= ROUTES =================
    private void drawRoutes(String source, String destination) {

        googleMap.clear();
        allRoutes.clear();
        routeRisk.clear();
        routeInfos.clear();
        weatherMarkers.clear();
        placeMarkers.clear();

        routeOptionsLayout.setVisibility(View.GONE);

        String url = "https://maps.googleapis.com/maps/api/directions/json"
                + "?origin=" + source
                + "&destination=" + destination
                + "&alternatives=true"
                + "&key=" + getString(R.string.google_maps_api_key);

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

                    JsonObject leg = route.getAsJsonArray("legs")
                            .get(0).getAsJsonObject();

                    int duration = leg.getAsJsonObject("duration").get("value").getAsInt();
                    int distance = leg.getAsJsonObject("distance").get("value").getAsInt();

                    List<LatLng> path = decodePolyline(points);


                    RouteInfo info = new RouteInfo();
                    info.path = path;
                    info.duration = duration;
                    info.distance = distance;
                    info.weatherRisk = 0;

                    routeInfos.add(info);

                    runOnUiThread(() -> {
                        Polyline polyline = drawRoute(path);
                        info.polyline = polyline;
                    });
                }

                runOnUiThread(() ->
                        routeOptionsLayout.setVisibility(View.VISIBLE));
            }
        });
    }

    private Polyline drawRoute(List<LatLng> path) {

        Polyline polyline = googleMap.addPolyline(
                new PolylineOptions()
                        .addAll(path)
                        .color(0xFF1E88E5)
                        .width(6)
        );

        allRoutes.add(polyline);
        routeRisk.put(polyline, 0);

        calculateRisk(path, polyline);

        return polyline;
    }

    // ================= WEATHER RISK =================
    private void calculateRisk(List<LatLng> path, Polyline polyline) {

        int step = Math.max(1, path.size() / 5);

        for (int i = 0; i < path.size(); i += step) {
            LatLng p = path.get(i);
            fetchWeatherRisk(p.latitude, p.longitude, polyline);
        }
    }

    private void fetchWeatherRisk(double lat, double lon, Polyline polyline) {

        String url = "https://api.weatherapi.com/v1/current.json"
                + "?key=" + getString(R.string.weatherapi_api_key)
                + "&q=" + lat + "," + lon;

        Request request = new Request.Builder().url(url).build();

        client.newCall(request).enqueue(new Callback() {

            @Override public void onFailure(Call call, IOException e) {}

            @Override
            public void onResponse(Call call, Response response) throws IOException {

                if (!response.isSuccessful()) return;

                JsonObject current = JsonParser.parseString(
                                response.body().string())
                        .getAsJsonObject()
                        .getAsJsonObject("current");

                String condition = current.getAsJsonObject("condition")
                        .get("text").getAsString();
                double wind = current.get("wind_kph").getAsDouble();
                double temp = current.get("temp_c").getAsDouble();

                int risk = routeRisk.get(polyline);

                if (condition.toLowerCase().contains("rain")) risk += 5;
                if (wind > 40) risk += 3;
                if (temp > 40) risk += 2;

                routeRisk.put(polyline, risk);

                for (RouteInfo r : routeInfos) {
                    if (r.polyline == polyline) {
                        r.weatherRisk = risk;
                        break;
                    }
                }
            }
        });
    }

    // ================= ROUTE SELECTION =================
    private void showWeatherSafeRoute() {
        RouteInfo best = routeInfos.stream()
                .min(Comparator.comparingInt(r -> r.weatherRisk))
                .orElse(null);
        if (best != null) showSingleRoute(best);
    }

    private void showFastestRoute() {
        RouteInfo best = routeInfos.stream()
                .min(Comparator.comparingInt(r -> r.duration))
                .orElse(null);
        if (best != null) showSingleRoute(best);
    }

    private void showFuelEfficientRoute() {
        RouteInfo best = routeInfos.stream()
                .min(Comparator.comparingInt(r -> r.distance))
                .orElse(null);
        if (best != null) showSingleRoute(best);
    }

    // ================= DISPLAY SINGLE ROUTE =================
    private void showSingleRoute(RouteInfo route) {

        googleMap.clear();
        weatherMarkers.clear();
        placeMarkers.clear();

        googleMap.addPolyline(new PolylineOptions()
                .addAll(route.path)
                .width(12)
                .color(0xFF2E7D32));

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

    // ================= WEATHER MARKERS =================
    private void showWeatherMarkers(List<LatLng> path) {

        int step = Math.max(1, path.size() / 5);

        for (int i = 0; i < path.size(); i += step) {

            LatLng p = path.get(i);
            String title = "Weather";

            if (i == 0) title = "Source Weather";
            if (i + step >= path.size()) title = "Destination Weather";

            fetchAndShowWeatherMarker(p, title);
        }
    }

    private void fetchAndShowWeatherMarker(LatLng point, String title) {

        String url = "https://api.weatherapi.com/v1/current.json"
                + "?key=" + getString(R.string.weatherapi_api_key)
                + "&q=" + point.latitude + "," + point.longitude;

        Request request = new Request.Builder().url(url).build();

        client.newCall(request).enqueue(new Callback() {

            @Override public void onFailure(Call call, IOException e) {}

            @Override
            public void onResponse(Call call, Response response) throws IOException {

                if (!response.isSuccessful()) return;

                JsonObject current = JsonParser.parseString(
                                response.body().string())
                        .getAsJsonObject()
                        .getAsJsonObject("current");

                double temp = current.get("temp_c").getAsDouble();
                String condition = current.getAsJsonObject("condition")
                        .get("text").getAsString();

                runOnUiThread(() -> {
                    Marker m = googleMap.addMarker(new MarkerOptions()
                            .position(point)
                            .title(title)
                            .snippet(temp + "°C | " + condition));
                    weatherMarkers.add(m);
                });
            }
        });
    }

    // ================= PLACES =================
    private void showPlacesAlongRoute(List<LatLng> path) {

        int step = Math.max(1, path.size() / 5);

        for (int i = 0; i < path.size(); i += step) {

            LatLng p = path.get(i);

            Marker m = googleMap.addMarker(new MarkerOptions()
                    .position(p)
                    .title("Nearby Place")
                    .snippet("Temple / Hospital / Fuel"));

            placeMarkers.add(m);
        }
    }

    // ================= POLYLINE DECODER =================
    private List<LatLng> decodePolyline(String encoded) {

        List<LatLng> poly = new ArrayList<>();
        int index = 0, len = encoded.length();
        int lat = 0, lng = 0;

        while (index < len) {

            int b, shift = 0, result = 0;

            // Decode latitude
            do {
                b = encoded.charAt(index++) - 63;
                result |= (b & 0x1f) << shift;
                shift += 5;
            } while (b >= 0x20);

            int dlat = ((result & 1) != 0) ? ~(result >> 1) : (result >> 1);
            lat += dlat;

            // Decode longitude
            shift = 0;
            result = 0;

            do {
                b = encoded.charAt(index++) - 63;
                result |= (b & 0x1f) << shift;
                shift += 5;
            } while (b >= 0x20);

            int dlng = ((result & 1) != 0) ? ~(result >> 1) : (result >> 1);
            lng += dlng;

            LatLng p = new LatLng(
                    lat / 1E5,
                    lng / 1E5
            );
            poly.add(p);
        }

        return poly;
    }

    static class RouteInfo {
        List<LatLng> path;
        int duration;
        int distance;
        int weatherRisk;
        Polyline polyline;
    }
}
