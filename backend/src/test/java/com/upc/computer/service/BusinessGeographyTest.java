package com.upc.computer.service;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BusinessGeographyTest {
    private final BusinessGeography geography = new BusinessGeography();

    @Test void resolvesExplicitCitiesAndMunicipalities() {
        assertEquals("深圳市", geography.resolve("广东省深圳市南山区科技园南路88号").name());
        assertEquals("北京市", geography.resolve("北京市朝阳区电竞产业园A座").name());
        assertEquals("苏州市", geography.resolve("江苏省苏州市工业园区").name());
        assertEquals("深圳市", geography.resolve("广东省深圳市科技园东区").name());
        assertEquals("深圳市", geography.resolve("广东省深圳市南山区科技园南区").name());
        assertEquals("中山市", geography.resolve("广东省中山市东区街道中山路88号").name());
    }

    @Test void doesNotPlaceUnknownOrStreetNamesIntoACity() {
        assertNull(geography.resolve(null));
        assertNull(geography.resolve("待补充"));
        assertEquals("青岛市", geography.resolve("山东省青岛市深圳路88号").name());
        assertNull(geography.resolve("科技园北京路88号"));
    }

    @Test void provinceOnlyLocationHasExplicitLowerResolution() {
        var region = geography.resolve("浙江省");
        assertEquals("浙江省", region.name());
        assertEquals("province", region.resolution());
        assertNull(geography.resolve("北京市/深圳市"));
    }

    @Test void mismatchedProvinceAndCityRemainUnlocated() {
        assertNull(geography.resolve("江苏省深圳市南山区"));
        assertNull(geography.resolve("广东省广州市/深圳市"));
        assertEquals("深圳市",geography.resolve("广东深圳市南山区").name());
    }
}
