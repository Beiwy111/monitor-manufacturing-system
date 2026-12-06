package com.upc.computer.training.graph;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.upc.computer.assistant.v2.tools.graphexport.GraphExport;
import java.security.MessageDigest;
import java.util.*;

/** Fingerprint persisted facts, excluding per-request transport IDs and times. */
public final class GraphSnapshotHash {
    private GraphSnapshotHash() {}
    public static String of(GraphExport source) {
        try {
            var facts=Map.of("scope",source.scope(),"complete",source.complete(),"nodes",source.nodes(),"edges",source.edges(),"missingLinks",source.missingLinks());
            byte[] bytes=new ObjectMapper().enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS).writeValueAsBytes(facts);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch(Exception error) { throw new IllegalStateException("Cannot fingerprint graph source",error); }
    }
}
