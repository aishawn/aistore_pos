package com.orithos.tenant;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SampleSnapshotResourceTest {

    @Test
    void bundledSnapshotHasAnExplicitIdentityAndIsReadableFromTheClasspath() {
        // snapshotInfo() reads the gzip resource only and does not touch a datasource.
        SampleDataSeeder.SnapshotInfo info = new SampleDataSeeder(null, new ObjectMapper()).snapshotInfo();
        assertEquals("sca-sample", info.datasetKey());
        assertEquals("sca", info.sourceStoreKey());
        assertTrue(info.datasetVersion().startsWith("sca-"), "sample snapshot must carry its captured version");
    }
}
