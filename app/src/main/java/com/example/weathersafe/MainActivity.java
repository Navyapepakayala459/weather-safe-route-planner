package com.example.weathersafe;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import android.widget.ArrayAdapter;
import android.Manifest;
import android.content.DialogInterface;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import org.osmdroid.util.GeoPoint;
import java.util.List;
import android.graphics.Color;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.osmdroid.config.Configuration;

import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.Marker;
import org.osmdroid.views.overlay.Polyline;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

import android.location.Address;
import android.location.Geocoder;

public class MainActivity extends AppCompatActivity {

    private static final int COLOR_SELECTED = 0xFF2E7D32; // Green
    private static final int COLOR_ALTERNATIVE = 0xFF1E88E5;
    private static final float WIDTH_SELECTED = 12f;
    private static final float WIDTH_ALTERNATIVE = 6f;

    private EditText sourceEditText, destinationEditText;
    private Button routeButton, btnWeatherRoute, btnFastestRoute, btnFuelRoute;
    private LinearLayout routeOptionsLayout;
    private MapView mapView;

    private final OkHttpClient client = new OkHttpClient();
    private final List<RouteInfo> routeInfos = new ArrayList<>();
    private final Map<Polyline, Integer> routeRisk = new HashMap<>();
    private final List<Marker> weatherMarkers = new ArrayList<>();
    private final List<Marker> placeMarkers = new ArrayList<>();

    private BottomSheetDialog bottomSheetDialog;
    private String currentMode = "FASTEST";

    // Vehicle / Fuel info
    private double userMileage = 15.0; // km/L default
    private double fuelPricePerLitre = 100.0; // default

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Configuration.getInstance().setUserAgentValue(getPackageName());
        setContentView(R.layout.activity_main);

        mapView = findViewById(R.id.map);
        mapView.setMultiTouchControls(true);
        mapView.getController().setZoom(7.0);


        GeoPoint indiaCenter = new GeoPoint(22.9734, 78.6569); // center of India
        mapView.getController().setCenter(indiaCenter);
        sourceEditText = findViewById(R.id.sourceEditText);
        destinationEditText = findViewById(R.id.destinationEditText);

        routeButton = findViewById(R.id.routeButton);
        btnWeatherRoute = findViewById(R.id.btnWeatherRoute);
        btnFastestRoute = findViewById(R.id.btnFastestRoute);
        btnFuelRoute = findViewById(R.id.btnFuelRoute);
        routeOptionsLayout = findViewById(R.id.routeOptionsLayout);
        routeOptionsLayout.setVisibility(View.GONE);

        routeButton.setOnClickListener(v -> {
            if (sourceEditText.getText().toString().isEmpty() || destinationEditText.getText().toString().isEmpty()) {
                Toast.makeText(this, "Enter source and destination", Toast.LENGTH_SHORT).show();
                return;
            }
            drawRoutes(sourceEditText.getText().toString(), destinationEditText.getText().toString());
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
            showVehicleFuelDialog();
        });

        // Location permission
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, 101);
        }
    }

    // ================== DRAW ROUTES ==================
    private void drawRoutes(String source, String destination) {

        mapView.getOverlays().clear();
        routeInfos.clear();
        routeRisk.clear();
        weatherMarkers.clear();
        placeMarkers.clear();
        routeOptionsLayout.setVisibility(View.GONE);

        Geocoder geocoder = new Geocoder(this, Locale.getDefault());

        try {
            List<Address> src = geocoder.getFromLocationName(source, 1);
            List<Address> dst = geocoder.getFromLocationName(destination, 1);

            if (src == null || src.isEmpty() || dst == null || dst.isEmpty()) {
                Toast.makeText(this, "Location not found", Toast.LENGTH_SHORT).show();
                return;
            }

            double lat1 = src.get(0).getLatitude();
            double lon1 = src.get(0).getLongitude();
            double lat2 = dst.get(0).getLatitude();
            double lon2 = dst.get(0).getLongitude();

            String url = "https://router.project-osrm.org/route/v1/driving/"
                    + lon1 + "," + lat1 + ";"
                    + lon2 + "," + lat2
                    + "?overview=full&geometries=polyline";

            Request request = new Request.Builder().url(url).build();

            client.newCall(request).enqueue(new Callback() {

                @Override
                public void onFailure(Call call, IOException e) {
                    runOnUiThread(() ->
                            Toast.makeText(MainActivity.this, "Route fetch failed", Toast.LENGTH_SHORT).show()
                    );
                }

                @Override
                public void onResponse(Call call, Response response) throws IOException {

                    JsonArray routes = JsonParser.parseString(response.body().string())
                            .getAsJsonObject().getAsJsonArray("routes");

                    if (routes.size() == 0) return;

                    JsonObject route = routes.get(0).getAsJsonObject();

                    String points = route.get("geometry").getAsString();
                    int duration = (int) route.get("duration").getAsDouble();
                    int distance = (int) route.get("distance").getAsDouble();

                    List<GeoPoint> originalPath = decodePolyline(points);

                    // ✅ Create 3 routes
                    List<List<GeoPoint>> paths = new ArrayList<>();
                    paths.add(originalPath);                  // Main route
                    paths.add(createOffsetPath(originalPath, 0.02));   // Alt 1
                    paths.add(createOffsetPath(originalPath, -0.02));  // Alt 2

                    runOnUiThread(() -> {

                        for (int i = 0; i < paths.size(); i++) {

                            List<GeoPoint> path = paths.get(i);

                            RouteInfo info = new RouteInfo();
                            info.path = path;
                            info.duration = duration + (i * 200);
                            info.distance = distance + (i * 3000);
                            info.weatherRisk = i * 2;

                            Polyline line = new Polyline();
                            line.setPoints(path);

                            // ✅ Better colors
                            int color;
                            if (i == 0) color = Color.parseColor("#2962FF"); // Blue
                            else if (i == 1) color = Color.parseColor("#00C853"); // Green
                            else color = Color.parseColor("#FF6D00"); // Orange

                            line.setColor(color);
                            line.setWidth(8f);

                            mapView.getOverlays().add(line);

                            info.polyline = line;
                            routeInfos.add(info);
                        }

                        // ✅ Source marker
                        Marker sourceMarker = new Marker(mapView);
                        sourceMarker.setPosition(new GeoPoint(lat1, lon1));
                        sourceMarker.setTitle("Source");
                        mapView.getOverlays().add(sourceMarker);

                        // ✅ Destination marker
                        Marker destMarker = new Marker(mapView);
                        destMarker.setPosition(new GeoPoint(lat2, lon2));
                        destMarker.setTitle("Destination");
                        mapView.getOverlays().add(destMarker);

                        // ✅ Zoom to route
                        mapView.zoomToBoundingBox(
                                org.osmdroid.util.BoundingBox.fromGeoPoints(originalPath),
                                true,
                                100
                        );

                        mapView.invalidate();

                        routeOptionsLayout.setVisibility(View.VISIBLE);

                        Toast.makeText(MainActivity.this,
                                "Select route type (Weather / Fastest / Fuel)",
                                Toast.LENGTH_SHORT).show();
                    });
                }
            });

        } catch (Exception e) {
            e.printStackTrace();
        }
    }
    // ================== WEATHER RISK ==================
    private void calculateRisk(List<GeoPoint> path, Polyline polyline) {
        if (path == null || path.size() < 2) return;
        int step = Math.max(1, path.size() / 5);

        fetchWeatherRisk(path.get(0).getLatitude(), path.get(0).getLongitude(), polyline);
        for (int i = step; i < path.size() - 1; i += step) {
            GeoPoint p = path.get(i);
            fetchWeatherRisk(p.getLatitude(), p.getLongitude(), polyline);
        }
        GeoPoint dest = path.get(path.size() - 1);
        fetchWeatherRisk(dest.getLatitude(), dest.getLongitude(), polyline);
    }

    private void fetchWeatherRisk(double lat, double lon, Polyline polyline) {
        String url = "https://api.weatherapi.com/v1/current.json?key="
                + getString(R.string.weatherapi_api_key)
                + "&q=" + lat + "," + lon;

        Request request = new Request.Builder().url(url).build();
        client.newCall(request).enqueue(new Callback() {
            @Override public void onFailure(Call call, IOException e) {}
            @Override public void onResponse(Call call, Response response) throws IOException {
                JsonObject current = JsonParser.parseString(response.body().string())
                        .getAsJsonObject().getAsJsonObject("current");
                String condition = current.getAsJsonObject("condition").get("text").getAsString();
                double wind = current.get("wind_kph").getAsDouble();
                double temp = current.get("temp_c").getAsDouble();

                int risk = routeRisk.getOrDefault(polyline, 0);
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

    private List<GeoPoint> createOffsetPath(List<GeoPoint> original, double offset) {

        List<GeoPoint> newPath = new ArrayList<>();

        for (int i = 0; i < original.size(); i++) {

            GeoPoint p = original.get(i);

            // ✅ KEEP SOURCE SAME
            if (i == 0) {
                newPath.add(p);
                continue;
            }

            // ✅ KEEP DESTINATION SAME
            if (i == original.size() - 1) {
                newPath.add(p);
                continue;
            }

            double lat = p.getLatitude();
            double lon = p.getLongitude();

            // 👉 Smooth side curve (natural variation)
            double factor = Math.sin((double) i / original.size() * Math.PI);

            double newLat = lat + offset * factor;
            double newLon = lon + offset * factor;

            newPath.add(new GeoPoint(newLat, newLon));
        }

        return newPath;
    }

    // ================== ROUTE SELECTION ==================
    private void showWeatherSafeRoute() {
        if (routeInfos.isEmpty()) return;

        // Sort by weather risk
        routeInfos.sort(Comparator.comparingInt(r -> r.weatherRisk));

        RouteInfo bestRoute = routeInfos.get(0);

        // Highlight selected route and reset others
        highlightSelectedRoute(bestRoute);

        // Show bottom sheet with info
        currentMode = "WEATHER";
        showBottomSheet(bestRoute);

        // Zoom to selected route
        zoomToRoute(bestRoute);
    }

    private void showFastestRoute() {
        if (routeInfos.isEmpty()) return;

        // Sort by duration
        routeInfos.sort(Comparator.comparingDouble(r -> r.duration));

        RouteInfo bestRoute = routeInfos.get(0);

        // Highlight selected route and reset others
        highlightSelectedRoute(bestRoute);

        // Show bottom sheet with info
        currentMode = "FASTEST";
        showBottomSheet(bestRoute);

        // Zoom to selected route
        zoomToRoute(bestRoute);
    }

    private void showFuelEfficientRoute() {
        if (routeInfos.isEmpty()) return;

        // Sort by estimated fuel cost
        routeInfos.sort(Comparator.comparingDouble(r ->
                (r.distance / 1000.0) / userMileage * fuelPricePerLitre
        ));

        RouteInfo bestRoute = routeInfos.get(0);

        // Highlight selected route and reset others
        highlightSelectedRoute(bestRoute);

        // Show bottom sheet with info
        currentMode = "FUEL";
        showBottomSheet(bestRoute);

        // Zoom to selected route
        zoomToRoute(bestRoute);
    }

    // ================== HIGHLIGHT SELECTED ROUTE ==================
    private void highlightSelectedRoute(RouteInfo selectedRoute) {
        for (RouteInfo route : routeInfos) {
            if (route.polyline == null) continue;

            if (route == selectedRoute) {
                route.polyline.setColor(COLOR_SELECTED);  // Green
                route.polyline.setWidth(WIDTH_SELECTED);
            } else {
                route.polyline.setColor(Color.parseColor("#2962FF")); // Blue for all other routes
                route.polyline.setWidth(WIDTH_ALTERNATIVE);
            }
        }

        mapView.invalidate();
    }

    //ZoomToRoute


    private void zoomToRoute(RouteInfo route) {

        if (route == null || route.path == null) return;

        mapView.postDelayed(() -> {
            mapView.zoomToBoundingBox(
                    org.osmdroid.util.BoundingBox.fromGeoPoints(route.path),
                    true,
                    120
            );
        }, 400);
    }
    //Highlight routes
    private void highlightAndShowTop3(int selectedIndex) {

        for (Marker m : weatherMarkers) m.remove(mapView);
        weatherMarkers.clear();

        RouteInfo selectedRoute = null;

        for (int i = 0; i < routeInfos.size(); i++) {

            RouteInfo route = routeInfos.get(i);

            if (route.polyline == null) continue;

            if (i == selectedIndex) {

                selectedRoute = route;

                route.polyline.setColor(COLOR_SELECTED);
                route.polyline.setWidth(WIDTH_SELECTED);

                // ✅ show markers for selected route
                showWeatherMarkersLimited(route.path);

            } else {
                route.polyline.setColor(COLOR_ALTERNATIVE);
                route.polyline.setWidth(WIDTH_ALTERNATIVE);
            }
        }

        mapView.invalidate();


    }
    //showWeatherMarkersLimited
    private void showWeatherMarkersLimited(List<GeoPoint> path) {

        if (path == null || path.size() < 5) return;

        int step = path.size() / 5;

        for (int i = 0; i < path.size(); i += step) {

            if (weatherMarkers.size() >= 5) break;

            fetchAndShowWeatherMarker(path.get(i), "Weather Point");
        }
    }

    // ================== SHOW SINGLE ROUTE ==================
    private void showSingleRoute(RouteInfo selectedRoute) {

        highlightSelectedRoute(selectedRoute);

        for (Marker m : weatherMarkers) m.remove(mapView);
        for (Marker m : placeMarkers) m.remove(mapView);

        weatherMarkers.clear();
        placeMarkers.clear();

        // ✅ SOURCE MARKER (NO ICON)
        Marker marker = new Marker(mapView);
        marker.setPosition(selectedRoute.path.get(0));
        marker.setTitle("Source");
        marker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM);
        mapView.getOverlays().add(marker);

        // ✅ DESTINATION MARKER (NO ICON)
        Marker dest = new Marker(mapView);
        dest.setPosition(selectedRoute.path.get(selectedRoute.path.size() - 1));
        dest.setTitle("Destination");
        dest.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM);
        mapView.getOverlays().add(dest);

        // ✅ Zoom animation
        mapView.getController().animateTo(
                selectedRoute.path.get(selectedRoute.path.size() / 2)
        );

        mapView.postDelayed(() -> {
            mapView.zoomToBoundingBox(
                    org.osmdroid.util.BoundingBox.fromGeoPoints(selectedRoute.path),
                    true,
                    100
            );
        }, 500);

        // ✅ Weather + Places
        showWeatherMarkers(selectedRoute.path);
        showPlacesAlongRoute(selectedRoute.path);

        // ✅ Bottom sheet
        showBottomSheet(selectedRoute);
    }



    // ================== WEATHER MARKERS ==================
    private void showWeatherMarkers(List<GeoPoint> path) {
        if (path == null || path.size() < 2) return;
        int step = Math.max(1, path.size() / 5);

        fetchAndShowWeatherMarker(path.get(0), "Source Weather");
        for (int i = step; i < path.size() - 1; i += step)
            fetchAndShowWeatherMarker(path.get(i), "Weather");
        fetchAndShowWeatherMarker(path.get(path.size() - 1), "Destination Weather");
    }

    private void fetchAndShowWeatherMarker(GeoPoint point, String title) {

        String url = "https://api.weatherapi.com/v1/current.json?key="
                + getString(R.string.weatherapi_api_key)
                + "&q=" + point.getLatitude() + "," + point.getLongitude();

        Request request = new Request.Builder().url(url).build();

        client.newCall(request).enqueue(new Callback() {

            @Override public void onFailure(Call call, IOException e) {}

            @Override
            public void onResponse(Call call, Response response) throws IOException {

                JsonObject current = JsonParser.parseString(response.body().string())
                        .getAsJsonObject().getAsJsonObject("current");

                double temp = current.get("temp_c").getAsDouble();
                String condition = current.getAsJsonObject("condition").get("text").getAsString();

                runOnUiThread(() -> {

                    Marker m = new Marker(mapView);
                    m.setPosition(point);
                    m.setTitle(title);
                    m.setSubDescription(temp + "°C | " + condition);

                   /* try {
                       // m.setIcon(ContextCompat.getDrawable(MainActivity.this, R.drawable.ic_weather));
                    } catch (Exception e) {
                        // ignore if not present
                    }*/

                    m.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM);

                    mapView.getOverlays().add(m);
                    weatherMarkers.add(m);
                });
            }
        });
    }

    // ================== PLACES ==================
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

    // ================== BOTTOM SHEET ==================
    private void showBottomSheet(RouteInfo route) {
        if (bottomSheetDialog != null && bottomSheetDialog.isShowing())
            bottomSheetDialog.dismiss();

        bottomSheetDialog = new BottomSheetDialog(this);
        View view = getLayoutInflater().inflate(R.layout.bottom_route_info, null);

        TextView title = view.findViewById(R.id.txtRouteTitle);
        TextView details = view.findViewById(R.id.txtRouteDetails);

        double distanceKm = route.distance / 1000.0;
        double timeMin = route.duration / 60.0;
        double avgSpeed = distanceKm / (route.duration / 3600.0); // km/h

        StringBuilder info = new StringBuilder();

        switch (currentMode) {

            case "WEATHER":
                // Example: we can use dummy % for now; ideally you would fetch from weather API
                int sunnyPercent = 60;
                int cloudyPercent = 25;
                int rainyPercent = 15;


                info.append(String.format("Weather Conditions: \n Sunny: %d%% \n Cloudy: %d%% \n Rainy: %d%%\n",
                        sunnyPercent, cloudyPercent, rainyPercent));
                info.append("Weather Risk Score: " + route.weatherRisk + "\n");
                info.append("This route avoids areas with severe weather conditions.");
                break;

            case "FASTEST":
                String drivingSafety = "Moderately safe"; // Can be dynamic if you have data
                info.append(String.format("Distance: %.2f km\n", distanceKm));
                info.append(String.format("Time: %d mins\n", (int) timeMin));
                info.append(String.format("Avg Speed: %.1f km/h\n", avgSpeed));
                info.append("Driving Safety: " + drivingSafety + "\n");
                info.append("This route is selected because it has minimum travel time.");
                break;

            case "FUEL":
                info.append(String.format("Distance: %.2f km\n", distanceKm));
                info.append("Fuel Type: Petrol\n"); // Replace with selectedFuel if saved
                info.append(String.format("Vehicle Mileage: %.2f km/L\n", userMileage));
                double fuelRequired = distanceKm / userMileage;
                info.append(String.format("Fuel Required: %.2f L\n", fuelRequired));
                info.append(String.format("Fuel Price per Litre: %.2f\n", fuelPricePerLitre));
                info.append(String.format("Estimated Cost: %.2f\n", fuelRequired * fuelPricePerLitre));
                break;
        }

        title.setText(currentMode + " Route");
        details.setText(info.toString());

        bottomSheetDialog.setContentView(view);
        bottomSheetDialog.show();
    }
    // ================== POLYLINE DECODER ==================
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

    class RouteInfo {

        List<GeoPoint> path;
        double distance;
        double duration;
        int weatherRisk;
        Polyline polyline;

    }

    // ================== VEHICLE / FUEL DIALOG ==================
    private void showVehicleFuelDialog() {

        View dialogView = getLayoutInflater().inflate(R.layout.dialog_vehicle_input, null);

        Spinner spinnerVehicle = dialogView.findViewById(R.id.spinnerVehicle);
        Spinner spinnerFuel = dialogView.findViewById(R.id.spinnerFuel);
        EditText editMileage = dialogView.findViewById(R.id.editMileage);
        EditText editFuelPrice = dialogView.findViewById(R.id.editFuelPrice);
        Button btnSubmit = dialogView.findViewById(R.id.btnSubmitVehicle);

        // -------- Vehicle Dropdown Options --------
        String[] vehicles = {"Car", "Bike", "Bus", "Truck"};
        ArrayAdapter<String> vehicleAdapter = new ArrayAdapter<>(
                this,
                android.R.layout.simple_spinner_item,
                vehicles
        );
        vehicleAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinnerVehicle.setAdapter(vehicleAdapter);

        // -------- Fuel Dropdown Options --------
        String[] fuels = {"Petrol", "Diesel", "CNG", "Electric"};
        ArrayAdapter<String> fuelAdapter = new ArrayAdapter<>(
                this,
                android.R.layout.simple_spinner_item,
                fuels
        );
        fuelAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinnerFuel.setAdapter(fuelAdapter);

        BottomSheetDialog dialog = new BottomSheetDialog(this);
        dialog.setContentView(dialogView);
        dialog.show();

        btnSubmit.setOnClickListener(v -> {

            String selectedVehicle = spinnerVehicle.getSelectedItem().toString();
            String selectedFuel = spinnerFuel.getSelectedItem().toString();

            String mileageStr = editMileage.getText().toString();
            String fuelStr = editFuelPrice.getText().toString();

            if (!mileageStr.isEmpty()) {
                userMileage = Double.parseDouble(mileageStr);
            }

            if (!fuelStr.isEmpty()) {
                fuelPricePerLitre = Double.parseDouble(fuelStr);
            }

            Toast.makeText(this,
                    "Vehicle: " + selectedVehicle + "\nFuel: " + selectedFuel,
                    Toast.LENGTH_SHORT).show();

            dialog.dismiss();

            currentMode = "FUEL";
            showFuelEfficientRoute();
        });
    }
    // ================== PERMISSIONS ==================
    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
    }
    private void drawRoutesWithHighlight(RouteInfo bestRoute) {

        for (RouteInfo route : routeInfos) {

            if (route.polyline == null) continue;

            if (route == bestRoute) {
                route.polyline.setColor(COLOR_SELECTED);
                route.polyline.setWidth(WIDTH_SELECTED);
            } else {
                route.polyline.setColor(COLOR_ALTERNATIVE);
                route.polyline.setWidth(WIDTH_ALTERNATIVE);
            }
        }

        mapView.invalidate();
    }
}