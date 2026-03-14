package com.example.weathersafe;

import androidx.appcompat.app.AppCompatActivity;

import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import android.location.Address;
import android.location.Geocoder;
import java.util.Locale;
import android.os.Looper;

import org.osmdroid.views.MapView;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.overlay.Marker;
import org.osmdroid.views.overlay.Polyline;
import org.osmdroid.config.Configuration;
import com.google.android.material.bottomsheet.BottomSheetDialog;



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
import android.Manifest;
import android.content.pm.PackageManager;
import android.location.Location;

import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

public class MainActivity extends AppCompatActivity  {
    private static final int COLOR_SELECTED = 0xFF2E7D32; // Green
    private static final int COLOR_ALTERNATIVE = 0xFF1E88E5;


    private static final float WIDTH_SELECTED = 12f;
    private static final float WIDTH_ALTERNATIVE = 6f;

    private EditText sourceEditText, destinationEditText;
    private Button routeButton;
    private Button btnWeatherRoute, btnFastestRoute, btnFuelRoute;
    private LinearLayout routeOptionsLayout;

    private TextView txtSpeed;


    private MapView mapView;
    private final OkHttpClient client = new OkHttpClient();

    private final List<RouteInfo> routeInfos = new ArrayList<>();
    private final Map<Polyline, Integer> routeRisk = new HashMap<>();

    private final List<Marker> weatherMarkers = new ArrayList<>();
    private final List<Marker> placeMarkers = new ArrayList<>();

    private BottomSheetDialog bottomSheetDialog;
    private String currentMode = "FASTEST";





    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Configuration.getInstance().setUserAgentValue(getPackageName());

        setContentView(R.layout.activity_main); // MUST COME FIRST

        // Map
        mapView = findViewById(R.id.map);
        mapView.setMultiTouchControls(true);

        // EditTexts
        sourceEditText = findViewById(R.id.sourceEditText);
        destinationEditText = findViewById(R.id.destinationEditText);

        // Buttons
        routeButton = findViewById(R.id.routeButton);
        btnWeatherRoute = findViewById(R.id.btnWeatherRoute);
        btnFastestRoute = findViewById(R.id.btnFastestRoute);
        btnFuelRoute = findViewById(R.id.btnFuelRoute);

        // Layout
        routeOptionsLayout = findViewById(R.id.routeOptionsLayout);

        routeOptionsLayout.setVisibility(View.GONE);

        routeButton.setOnClickListener(v -> {

            if (sourceEditText.getText().toString().isEmpty()
                    || destinationEditText.getText().toString().isEmpty()) {

                Toast.makeText(this, "Enter source and destination", Toast.LENGTH_SHORT).show();
                return;
            }

            drawRoutes(
                    sourceEditText.getText().toString(),
                    destinationEditText.getText().toString()
            );
        });

        btnWeatherRoute.setOnClickListener(v -> {
            currentMode = "WEATHER";
            showWeatherSafeRoute();
        });

        btnFastestRoute.setOnClickListener(v -> {
            currentMode = "FASTEST";
            showFastestRoute();
        });

        btnFuelRoute.setOnClickListener(v -> {
            currentMode = "FUEL";
            showFuelEfficientRoute();
        });

        // Location permission
        if (ContextCompat.checkSelfPermission(this,
                Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {

            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.ACCESS_FINE_LOCATION},
                    101);
        }
    }





    private void startSpeedUpdates() {

        if (ActivityCompat.checkSelfPermission(this,
                Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            return;
        }


    }
    @Override
    protected void onPause() {
        super.onPause();

    }




    private void getCurrentLocation() {

        if (ActivityCompat.checkSelfPermission(this,
                Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            return;
        }


    }
    // ================= ROUTES =================
    private void drawRoutes(String source, String destination) {

        mapView.getOverlays().clear();
        routeInfos.clear();
        routeRisk.clear();
        weatherMarkers.clear();
        placeMarkers.clear();

        routeOptionsLayout.setVisibility(View.GONE);

        Geocoder geocoder = new Geocoder(this, Locale.getDefault());

        List<Address> src = null;
        List<Address> dst = null;

        try {
            src = geocoder.getFromLocationName(source, 1);
            dst = geocoder.getFromLocationName(destination, 1);
        } catch (IOException e) {
            e.printStackTrace();
        }

        if (src == null || src.isEmpty() || dst == null || dst.isEmpty()) {
            runOnUiThread(() ->
                    Toast.makeText(this, "Location not found", Toast.LENGTH_SHORT).show());
            return;
        }

        double lat1 = src.get(0).getLatitude();
        double lon1 = src.get(0).getLongitude();

        double lat2 = dst.get(0).getLatitude();
        double lon2 = dst.get(0).getLongitude();

        String url = "https://router.project-osrm.org/route/v1/driving/"
                + lon1 + "," + lat1 + ";"
                + lon2 + "," + lat2
                + "?overview=full&geometries=polyline&alternatives=true";

        Request request = new Request.Builder().url(url).build();

        client.newCall(request).enqueue(new Callback() {

            @Override
            public void onFailure(Call call, IOException e) { }

            @Override
            public void onResponse(Call call, Response response) throws IOException {

                JsonArray routes = JsonParser.parseString(
                                response.body().string())
                        .getAsJsonObject()
                        .getAsJsonArray("routes");

                for (int i = 0; i < routes.size(); i++) {

                    JsonObject route = routes.get(i).getAsJsonObject();
                    String points = route.get("geometry").getAsString();

                    int duration = (int) route.get("duration").getAsDouble();
                    int distance = (int) route.get("distance").getAsDouble();

                    List<GeoPoint> path = decodePolyline(points);

                    RouteInfo info = new RouteInfo();
                    info.path = path;
                    info.duration = duration;
                    info.distance = distance;
                    info.weatherRisk = 0;

                    routeInfos.add(info);

                    runOnUiThread(() -> {

                        Polyline line = new Polyline();
                        line.setPoints(path);
                        line.setColor(0xFF1E88E5);
                        line.setWidth(6f);

                        mapView.getOverlays().add(line);

                        info.polyline = line;

                        routeRisk.put(line, 0);

                        calculateRisk(path, line);

                        mapView.invalidate();
                    });
                }

                runOnUiThread(() ->
                        routeOptionsLayout.setVisibility(View.VISIBLE));
            }
        });
    }

    // ================= WEATHER RISK =================
    private void calculateRisk(List<GeoPoint> path, Polyline polyline) {

        if (path == null || path.size() < 2) return;

        int step = Math.max(1, path.size() / 5);

        // Source
        fetchWeatherRisk(path.get(0).getLatitude(), path.get(0).getLongitude(), polyline);

        // Intermediate points
        for (int i = step; i < path.size() - 1; i += step) {
            GeoPoint p = path.get(i);
            fetchWeatherRisk(p.getLatitude(), p.getLongitude(), polyline);

        }

        // Destination
        GeoPoint dest = path.get(path.size() - 1);
        fetchWeatherRisk(dest.getLatitude(), dest.getLongitude(), polyline);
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
        if (best != null) {
            showSingleRoute(best);
            showBottomSheet(best, "WEATHER");
        }
    }

    private void showFastestRoute() {
        RouteInfo best = routeInfos.stream()
                .min(Comparator.comparingInt(r -> r.duration))
                .orElse(null);
        if (best != null) {
            showSingleRoute(best);
            showBottomSheet(best, "FASTEST");
        }
    }

    private void showFuelEfficientRoute() {
        RouteInfo best = routeInfos.stream()
                .min(Comparator.comparingInt(r -> r.distance))
                .orElse(null);
        if (best != null) {
            showSingleRoute(best);
            showBottomSheet(best, "FUEL");
        }
    }

    // ================= DISPLAY SINGLE ROUTE =================
    private void showSingleRoute(RouteInfo selectedRoute) {

        // 1️⃣ Highlight properly
        highlightSelectedRoute(selectedRoute);

        // 2️⃣ Remove old markers
        for (Marker m : weatherMarkers) m.remove(mapView);
        for (Marker m : placeMarkers)m.remove(mapView);
        weatherMarkers.clear();
        placeMarkers.clear();

        // 3️⃣ Add source & destination markers
        Marker marker = new Marker(mapView);
        marker.setPosition(selectedRoute.path.get(0));
        marker.setTitle("Source");
        mapView.getOverlays().add(marker);

        Marker dest = new Marker(mapView);
        dest.setPosition(selectedRoute.path.get(selectedRoute.path.size() - 1));
        dest.setTitle("Destination");
        mapView.getOverlays().add(dest);

        mapView.getController().setZoom(7.0);
        mapView.getController().setCenter(selectedRoute.path.get(0));

        // 4️⃣ Show weather + places
        showWeatherMarkers(selectedRoute.path);
        showPlacesAlongRoute(selectedRoute.path);
    }


    // ================= WEATHER MARKERS =================
    private void showWeatherMarkers(List<GeoPoint> path) {

        if (path == null || path.size() < 2) return;

        int step = Math.max(1, path.size() / 5);

        // Source weather
        fetchAndShowWeatherMarker(path.get(0), "Source Weather");

        // Intermediate points
        for (int i = step; i < path.size() - 1; i += step) {
            fetchAndShowWeatherMarker(path.get(i), "Weather");
        }

        // Destination weather (EXPLICIT)
        fetchAndShowWeatherMarker(
                path.get(path.size() - 1),
                "Destination Weather"
        );
    }


    private void fetchAndShowWeatherMarker(GeoPoint point, String title){

        String url = "https://api.weatherapi.com/v1/current.json?key="
                + getString(R.string.weatherapi_api_key)
                + "&q=" + point.getLatitude() + "," + point.getLongitude();

        Request request = new Request.Builder().url(url).build();

        client.newCall(request).enqueue(new Callback() {

            @Override public void onFailure(Call call, IOException e) {}

            @Override
            public void onResponse(Call call, Response response) throws IOException {

                JsonObject current = JsonParser.parseString(
                                response.body().string())
                        .getAsJsonObject()
                        .getAsJsonObject("current");

                double temp = current.get("temp_c").getAsDouble();
                String condition = current.getAsJsonObject("condition")
                        .get("text").getAsString();

                runOnUiThread(() -> {
                    Marker m = new Marker(mapView);
                    m.setPosition(point);
                    m.setTitle(title);
                    m.setSubDescription(temp + "°C | " + condition);
                    mapView.getOverlays().add(m);


                    weatherMarkers.add(m);
                });
            }
        });
    }

    // ================= PLACES =================
    private void showPlacesAlongRoute(List<GeoPoint> path) {

        int step = Math.max(1, path.size() / 5);

        for (int i = 0; i < path.size(); i += step) {


            GeoPoint p = path.get(i);

            Marker m = new Marker(mapView);
            m.setPosition(p);
            m.setTitle("Nearby Place");
            m.setSubDescription("Temple / Hospital / Fuel");

            mapView.getOverlays().add(m);
            placeMarkers.add(m);

        }
    }

    // ================= BOTTOM SHEET =================
    private void showBottomSheet(RouteInfo route, String type) {

        if (bottomSheetDialog != null && bottomSheetDialog.isShowing()) {
            bottomSheetDialog.dismiss();
        }

        bottomSheetDialog = new BottomSheetDialog(this);
        View view = getLayoutInflater()
                .inflate(R.layout.bottom_route_info, null);

        TextView title = view.findViewById(R.id.txtRouteTitle);
        TextView details = view.findViewById(R.id.txtRouteDetails);

        double distanceKm = route.distance / 1000.0;
        double timeMin = route.duration / 60.0;
        double avgSpeed = distanceKm / (route.duration / 3600.0); // km/h

        if (type.equals("FASTEST")) {

            title.setText("Fastest Route");

            String safety;
            if (avgSpeed < 40) safety = "High Safety";
            else if (avgSpeed < 70) safety = "Moderate Safety";
            else safety = "Low Safety (High Speed)";

            details.setText(
                    "Distance : " + String.format("%.2f", distanceKm) + " km\n" +
                            "Time Taken : " + (int) timeMin + " mins\n" +
                            "Average Speed : " + String.format("%.1f", avgSpeed) + " km/h\n" +
                            "Driving Safety : " + safety + "\n\n" +
                            "This route is selected because it has the minimum travel time."
            );

        } else if (type.equals("WEATHER")) {

            title.setText("Weather Safe Route");

            // Derive percentages from risk score (0–10)
            int rain = Math.min(route.weatherRisk * 10, 100);
            int cloudy = Math.min(100 - rain, 40);
            int sunny = 100 - rain - cloudy;

            details.setText(
                    "Sunny : " + sunny + "%\n" +
                            "Cloudy : " + cloudy + "%\n" +
                            "Rainy : " + rain + "%\n\n" +
                            "Weather Risk Score : " + route.weatherRisk + "\n\n" +
                            "This route avoids areas with severe weather conditions."
            );

        } else { // FUEL

            title.setText("Fuel Efficient Route");

            double mileage = 15.0; // km per litre
            double fuelNeeded = distanceKm / mileage;

            details.setText(
                    "Distance : " + String.format("%.2f", distanceKm) + " km\n" +
                            "Vehicle Mileage : 15 km/L\n" +
                            "Estimated Fuel Required : " + String.format("%.2f", fuelNeeded) + " L\n\n" +
                            "This route minimizes fuel consumption based on distance."
            );
        }

        bottomSheetDialog.setContentView(view);
        bottomSheetDialog.show();
    }


    // ================= POLYLINE DECODER =================
    private List<GeoPoint> decodePolyline(String encoded) {

        List<GeoPoint> poly = new ArrayList<>();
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

            poly.add(new GeoPoint(lat / 1E5, lng / 1E5));
        }

        return poly;
    }

    static class RouteInfo {
        List<GeoPoint> path;
        int duration;
        int distance;
        int weatherRisk;
        Polyline polyline;
    }
    private void highlightSelectedRoute(RouteInfo selectedRoute) {

        for (RouteInfo route : routeInfos) {

            if (route.polyline == null) continue;

            if (route == selectedRoute) {
                route.polyline.setColor(0xFF2E7D32); // Green
                route.polyline.setWidth(12);
            } else {
                route.polyline.setColor(0xFF1E88E5); // Blue
                route.polyline.setWidth(6);
            }
        }
    }


    @Override
    public void onRequestPermissionsResult(int requestCode,
                                           String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);

        if (requestCode == 101) {
            if (grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED) {

                getCurrentLocation();
            }
        }
    }
    }


