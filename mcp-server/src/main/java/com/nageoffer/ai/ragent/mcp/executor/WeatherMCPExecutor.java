package com.nageoffer.ai.ragent.mcp.executor;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.nageoffer.ai.ragent.mcp.core.MCPToolDefinition;
import com.nageoffer.ai.ragent.mcp.core.MCPToolExecutor;
import com.nageoffer.ai.ragent.mcp.core.MCPToolRequest;
import com.nageoffer.ai.ragent.mcp.core.MCPToolResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
public class WeatherMCPExecutor implements MCPToolExecutor {

    private static final String TOOL_ID = "weather_query";
    private static final String GEO_API = "https://geocoding-api.open-meteo.com/v1/search?count=5&name=%s&language=%s&format=json";
    private static final String FORECAST_API = "https://api.open-meteo.com/v1/forecast?latitude=%s&longitude=%s&timezone=auto&current=temperature_2m,relative_humidity_2m,wind_speed_10m,weather_code&daily=weather_code,temperature_2m_max,temperature_2m_min";

    private final RestTemplate restTemplate = new RestTemplate();

    @Override
    public MCPToolDefinition getToolDefinition() {
        Map<String, MCPToolDefinition.ParameterDef> parameters = new LinkedHashMap<>();
        parameters.put("location", MCPToolDefinition.ParameterDef.builder()
            .description("City or region name, e.g. Beijing, Shanghai, Shenzhen")
                .type("string")
                .required(true)
                .build());
        parameters.put("queryType", MCPToolDefinition.ParameterDef.builder()
                .description("current for realtime weather, forecast for multi-day forecast")
                .type("string")
                .required(false)
                .defaultValue("current")
                .enumValues(List.of("current", "forecast"))
                .build());
        parameters.put("days", MCPToolDefinition.ParameterDef.builder()
                .description("Only for forecast, range 1-7, default 3")
                .type("integer")
                .required(false)
                .defaultValue(3)
                .build());
        return MCPToolDefinition.builder()
                .toolId(TOOL_ID)
                .description("Query real weather data from Open-Meteo API")
                .parameters(parameters)
                .requireUserId(false)
                .build();
    }

    @Override
    public MCPToolResponse execute(MCPToolRequest request) {
        try {
            String location = request.getStringParameter("location");
            if (location == null || location.isBlank()) {
                location = request.getStringParameter("city");
            }
            if (location == null || location.isBlank()) {
                return MCPToolResponse.error(TOOL_ID, "INVALID_PARAMS", "location is required");
            }
            String queryType = request.getStringParameter("queryType");
            if (queryType == null || queryType.isBlank()) {
                queryType = "current";
            }
            Integer days = request.getParameter("days");
            int forecastDays = (days == null) ? 3 : Math.max(1, Math.min(days, 7));

            JsonObject geo = geocode(location);
            if (geo == null) {
                log.warn("weather_query geocoding failed, location={}", location);
                return MCPToolResponse.error(TOOL_ID, "CITY_NOT_FOUND", "No geocoding result for location: " + location);
            }
            String cityName = geo.get("name").getAsString();
            double latitude = geo.get("latitude").getAsDouble();
            double longitude = geo.get("longitude").getAsDouble();
            String country = geo.has("country") ? geo.get("country").getAsString() : "";

            JsonObject forecastPayload = fetchForecast(latitude, longitude);
            if (forecastPayload == null) {
                log.warn("weather_query upstream weather api failed, location={}, latitude={}, longitude={}",
                        location, latitude, longitude);
                return MCPToolResponse.error(TOOL_ID, "UPSTREAM_ERROR", "Failed to fetch weather data");
            }

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("location", location);
            data.put("resolvedCity", cityName);
            data.put("country", country);
            data.put("latitude", latitude);
            data.put("longitude", longitude);
            data.put("queryType", queryType);
            data.put("days", forecastDays);

            String text = "forecast".equalsIgnoreCase(queryType)
                    ? buildForecastText(cityName, country, forecastDays, forecastPayload)
                    : buildCurrentText(cityName, country, forecastPayload);

            data.put("text", text);
            return MCPToolResponse.success(TOOL_ID, text, data);
        } catch (Exception e) {
            log.error("weather_query failed", e);
            return MCPToolResponse.error(TOOL_ID, "EXECUTION_ERROR", e.getMessage());
        }
    }

    private JsonObject geocode(String city) {
        JsonObject result = tryGeocode(city, "zh");
        if (result != null) {
            return result;
        }

        result = tryGeocode(city, "en");
        if (result != null) {
            return result;
        }
        return tryGeocode(city, "");
    }

    private JsonObject tryGeocode(String city, String language) {
        String encoded = URLEncoder.encode(city, StandardCharsets.UTF_8);
        String lang = language == null ? "" : language;
        String body = restTemplate.getForObject(String.format(GEO_API, encoded, lang), String.class);
        if (body == null || body.isBlank()) {
            return null;
        }
        JsonObject root = JsonParser.parseString(body).getAsJsonObject();
        if (!root.has("results")) {
            return null;
        }
        JsonArray results = root.getAsJsonArray("results");
        if (results.isEmpty()) {
            return null;
        }

        JsonObject bestMatch = null;
        for (int i = 0; i < results.size(); i++) {
            JsonObject candidate = results.get(i).getAsJsonObject();
            if (candidate == null) {
                continue;
            }
            if (isExactNameMatch(city, candidate)) {
                bestMatch = candidate;
                break;
            }
            if (bestMatch == null) {
                bestMatch = candidate;
            }
        }

        if (bestMatch != null) {
            log.info("weather_query geocoding hit, location={}, resolvedName={}, latitude={}, longitude={}, language={}",
                    city,
                    bestMatch.has("name") ? bestMatch.get("name").getAsString() : "",
                    bestMatch.has("latitude") ? bestMatch.get("latitude").getAsDouble() : null,
                    bestMatch.has("longitude") ? bestMatch.get("longitude").getAsDouble() : null,
                    language);
        }
        return bestMatch;
    }

    private boolean isExactNameMatch(String city, JsonObject candidate) {
        if (candidate == null || !candidate.has("name") || candidate.get("name").isJsonNull()) {
            return false;
        }
        String candidateName = candidate.get("name").getAsString();
        return city != null && !city.isBlank() && city.equalsIgnoreCase(candidateName);
    }

    private JsonObject fetchForecast(double latitude, double longitude) {
        String body = restTemplate.getForObject(String.format(FORECAST_API, latitude, longitude), String.class);
        if (body == null || body.isBlank()) {
            return null;
        }
        return JsonParser.parseString(body).getAsJsonObject();
    }

    private String buildCurrentText(String cityName, String country, JsonObject payload) {
        JsonObject current = payload.getAsJsonObject("current");
        int weatherCode = current.get("weather_code").getAsInt();
        String label = weatherCodeToText(weatherCode);
        String countrySuffix = country.isBlank() ? "" : ", " + country;
        return String.format(
                "Current weather for %s%s%nCondition: %s (code=%d)%nTemperature: %.1f C%nHumidity: %.0f%%%nWind Speed: %.1f km/h",
                cityName, countrySuffix, label, weatherCode,
                current.get("temperature_2m").getAsDouble(),
                current.get("relative_humidity_2m").getAsDouble(),
                current.get("wind_speed_10m").getAsDouble()
        );
    }

    private String buildForecastText(String cityName, String country, int days, JsonObject payload) {
        JsonObject daily = payload.getAsJsonObject("daily");
        JsonArray times = daily.getAsJsonArray("time");
        JsonArray maxTemps = daily.getAsJsonArray("temperature_2m_max");
        JsonArray minTemps = daily.getAsJsonArray("temperature_2m_min");
        JsonArray weatherCodes = daily.getAsJsonArray("weather_code");
        String countrySuffix = country.isBlank() ? "" : ", " + country;

        StringBuilder sb = new StringBuilder();
        sb.append("Forecast for ").append(cityName).append(countrySuffix).append(System.lineSeparator());
        int size = Math.min(days, times.size());
        for (int i = 0; i < size; i++) {
            LocalDate date = LocalDate.parse(times.get(i).getAsString());
            int code = weatherCodes.get(i).getAsInt();
            sb.append(String.format(
                    "%s: %s, %.1f C ~ %.1f C%n",
                    date,
                    weatherCodeToText(code),
                    minTemps.get(i).getAsDouble(),
                    maxTemps.get(i).getAsDouble()
            ));
        }
        return sb.toString().trim();
    }

    private String weatherCodeToText(int code) {
        return switch (code) {
            case 0 -> "Clear sky";
            case 1, 2, 3 -> "Partly cloudy";
            case 45, 48 -> "Fog";
            case 51, 53, 55 -> "Drizzle";
            case 56, 57 -> "Freezing drizzle";
            case 61, 63, 65 -> "Rain";
            case 66, 67 -> "Freezing rain";
            case 71, 73, 75, 77 -> "Snow";
            case 80, 81, 82 -> "Rain showers";
            case 85, 86 -> "Snow showers";
            case 95, 96, 99 -> "Thunderstorm";
            default -> "Unknown";
        };
    }
}
