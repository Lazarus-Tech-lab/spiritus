package ru.spiritus.infrastructure.geoip;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MaxMindGeoIpAdapterTest {
    @Test
    void missingFileGivesEmpty() {
        MaxMindGeoIpAdapter a = new MaxMindGeoIpAdapter("./target/definitely-missing.mmdb");
        assertTrue(a.lookup("8.8.8.8").isEmpty());
        assertTrue(new MaxMindGeoIpAdapter("").lookup("8.8.8.8").isEmpty());
        assertTrue(a.lookup(null).isEmpty());
        assertTrue(a.lookup("not an ip").isEmpty());
    }

    @Test
    void privateAddressesAreDetected() {
        for (String ip : new String[]{"127.0.0.1", "10.1.2.3", "192.168.0.5", "172.16.0.1", "::1", "fe80::1", "fd00::1", "100.64.1.1"}) {
            assertTrue(MaxMindGeoIpAdapter.isPrivate(MaxMindGeoIpAdapter.parseLiteral(ip)), ip);
        }
        assertFalse(MaxMindGeoIpAdapter.isPrivate(MaxMindGeoIpAdapter.parseLiteral("8.8.8.8")));
        assertNull(MaxMindGeoIpAdapter.parseLiteral("example.com"));
    }
}
