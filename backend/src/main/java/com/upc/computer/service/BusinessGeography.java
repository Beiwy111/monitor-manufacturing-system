package com.upc.computer.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import java.io.IOException;
import java.util.*;

/** Offline administrative-center lookup. Coordinates describe cities, never customer premises. */
@Component
public class BusinessGeography {
    public record Region(String code, String name, String province, double longitude, double latitude, String resolution) {}
    private final List<Region> regions;

    public BusinessGeography() {
        try (var input = new ClassPathResource("geo/china-centers.json").getInputStream()) {
            regions = new ObjectMapper().readValue(input, new TypeReference<List<Region>>() {});
        } catch (IOException ex) {
            throw new IllegalStateException("Cannot load bundled business geography", ex);
        }
    }

    public Region resolve(String address) {
        if (address == null || address.isBlank()) return null;
        String text = address.replaceAll("\\s+", "").replaceFirst("^(中华人民共和国|中国)", "");
        List<Region> exact = regions.stream().filter(r -> "city".equals(r.resolution()) && text.contains(r.name()))
            .filter(r -> r.name().matches(".*(市|自治州|地区|盟|特别行政区)$") || text.startsWith(r.province()+r.name())).toList();
        // Multiple cities are ambiguous (a route or conflicting address), not a destination.
        if (exact.size() > 1) return null;
        if (exact.size() == 1) {
            Region r = exact.get(0);
            String prefix = text.substring(0, text.indexOf(r.name()));
            if (prefix.isEmpty() || prefix.equals(r.province()) || prefix.equals(shortProvince(r.province()))) return r;
            return null;
        }
        // Common addresses omit 市, but a city must occur at the address prefix, never inside a street name.
        List<Region> shortMatches = regions.stream().filter(r -> "city".equals(r.resolution()))
            .filter(r -> r.name().endsWith("市") && r.name().length() > 2)
            .filter(r -> text.startsWith(r.name().substring(0,r.name().length()-1))
                || text.startsWith(r.province()+r.name().substring(0,r.name().length()-1))
                || text.startsWith(shortProvince(r.province())+r.name().substring(0,r.name().length()-1)))
            .toList();
        if (shortMatches.size() == 1) {
            Region r=shortMatches.get(0);
            String rest=text.substring(text.indexOf(r.name().substring(0,r.name().length()-1))+r.name().length()-1);
            if (!rest.startsWith("路") && !rest.startsWith("街") && !rest.startsWith("道")) return r;
        }
        return regions.stream().filter(r -> "province".equals(r.resolution()) && text.startsWith(r.name())).findFirst().orElse(null);
    }

    private static String shortProvince(String province) { return province.replaceAll("(省|市)$", ""); }
}
