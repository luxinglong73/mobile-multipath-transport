package com.neu.acceleration.thread;

import com.neu.entities.LinkMsg;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Auxiliary ICMP measurement only; never holds the link lock during process I/O. */
public class PingRunnable implements Runnable {
    private static final Pattern TIME = Pattern.compile("time[=<]([0-9]+(?:\\.[0-9]+)?)\\s*ms");
    private final LinkMsg linkMsg;
    private volatile boolean cancelled;
    private volatile Process process;

    public PingRunnable(LinkMsg linkMsg) { this.linkMsg = linkMsg; }
    public void cancel() {
        cancelled = true;
        Process current = process;
        if (current != null) current.destroy();
    }
    protected Process startProbe(InetAddress target) throws IOException {
        ProcessBuilder builder = new ProcessBuilder("ping", "-n", "-c", "1", "-W", "2", target.getHostAddress());
        builder.environment().put("LC_ALL", "C");
        builder.redirectErrorStream(true);
        return builder.start();
    }
    @Override public void run() {
        while (!cancelled && !Thread.currentThread().isInterrupted()) {
            InetAddress target;
            int session;
            synchronized (linkMsg) { target = linkMsg.dstIP; session = linkMsg.getSession(); }
            try {
                if (target != null) {
                    Process current = startProbe(target);
                    process = current;
                    if (cancelled || Thread.currentThread().isInterrupted()) {
                        current.destroy();
                        break;
                    }
                    try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                            current.getInputStream(), StandardCharsets.UTF_8))) {
                        String line;
                        while (!cancelled && (line = reader.readLine()) != null) {
                            float delay = getDelay(line);
                            if (delay >= 0) linkMsg.publishPingDelay(this, session, target, delay);
                            // A reconnect may clear dstIP; compare the immutable snapshot.
                            if (!target.equals(linkMsg.dstIP)) break;
                        }
                    } finally { current.destroy(); process = null; }
                }
            } catch (IOException e) {
                if (!cancelled) System.err.println("Auxiliary ping failed: " + e.getMessage());
            } finally {
                Process current = process;
                if (current != null) current.destroy();
                process = null;
            }
            try { Thread.sleep(1000); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
        }
    }
    float getDelay(String line) {
        Matcher matcher = TIME.matcher(line);
        return matcher.find() ? Float.parseFloat(matcher.group(1)) : -1;
    }
}
