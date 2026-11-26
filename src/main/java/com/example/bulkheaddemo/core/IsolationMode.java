package com.example.bulkheaddemo.core;

/** How resources are partitioned for a request. */
public enum IsolationMode {

    /** One pool shared by every dependency. A slow dependency can consume it all. */
    SHARED,

    /** A separate pool per dependency. A slow dependency only fills its own pool. */
    BULKHEAD,

    /** A separate set of per-dependency pools per cell. A noisy cell cannot affect another. */
    CELL
}
