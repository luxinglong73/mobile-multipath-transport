package com.neu.tun;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;

/**
 * Linux TUN device wrapper via JNI.
 *
 * Library resolution priority (loaded lazily when {@link #open()} is invoked):
 * 1. JVM system property: -Dtun.lib.path=/path/to/tunDevice.so
 * 2. Environment variable: TUN_LIB_PATH=/path/to/tunDevice.so
 * 3. Relative paths under current working directory:
 *    - ./src/main/jni/lib/tunDevice.so
 *    - ./lib/tunDevice.so
 * 4. Standard java.library.path lookup: System.loadLibrary("tunDevice")
 */
public class TunDevice {

    private static volatile boolean nativeLoaded = false;

    public static synchronized void ensureNativeLoaded() {
        if (nativeLoaded) {
            return;
        }
        String explicitPath = System.getProperty("tun.lib.path");
        if (explicitPath == null || explicitPath.trim().isEmpty()) {
            explicitPath = System.getenv("TUN_LIB_PATH");
        }
        if (explicitPath != null && !explicitPath.trim().isEmpty()) {
            File f = new File(explicitPath.trim());
            System.load(f.getAbsolutePath());
            nativeLoaded = true;
            return;
        }
        String[] candidates = new String[]{
                "src/main/jni/lib/tunDevice.so",
                "lib/tunDevice.so"
        };
        for (String rel : candidates) {
            File candidate = new File(rel);
            if (candidate.isFile()) {
                System.load(candidate.getAbsolutePath());
                nativeLoaded = true;
                return;
            }
        }
        System.loadLibrary("tunDevice");
        nativeLoaded = true;
    }

    public TunDevice(String deviceName) {
        this.deviceName = deviceName;
    }

    private int fd = -1;
    private String deviceName;

    private static native int open(String deviceName) throws IOException;
    private static native int read(String deviceName, int deviceHandle, ByteBuffer dst) throws IOException;
    private static native int write(String deviceName, int deviceHandle, ByteBuffer src) throws IOException;
    private static native void close(String deviceName, int deviceHandle) throws IOException;
    private static native byte[] readTest(int deviceHandle);

    public int open() throws IOException {
        ensureNativeLoaded();
        fd = open(deviceName);
        return fd;
    }

    public int read(ByteBuffer packet) throws IOException {
        return read(deviceName, fd, packet);
    }

    public int write(ByteBuffer packet) throws IOException {
        return write(deviceName, fd, packet);
    }

    public void close() throws IOException {
        close(deviceName, fd);
    }

    public byte[] readTest() {
        return readTest(fd);
    }
}
