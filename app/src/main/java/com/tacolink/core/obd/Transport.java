package com.tacolink.core.obd;

import java.io.IOException;

/**
 * A byte pipe to an ELM327/STN-compatible OBD adapter (USB serial, Bluetooth SPP, Wi-Fi TCP or the simulator).
 * Implementations must be safe to call from a single worker thread.
 */
public interface Transport {
    /** Write all bytes. */
    void write(byte[] data) throws IOException;

    /**
     * Read up to buf.length bytes, waiting at most timeoutMs for the first byte.
     * @return number of bytes read, 0 on timeout, -1 if the link is closed.
     */
    int read(byte[] buf, int timeoutMs) throws IOException;

    void close();

    /** Human readable name, e.g. "USB OBDLink EX". */
    String name();
}
