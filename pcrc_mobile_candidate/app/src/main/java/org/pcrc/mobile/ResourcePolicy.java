package org.pcrc.mobile;

public final class ResourcePolicy {
    public static final long STOP_BYTES = 100L * 1024L * 1024L;
    public static final long WAIT_BYTES = 200L * 1024L * 1024L;
    public static final long RESUME_BYTES = 250L * 1024L * 1024L;

    public enum Decision { STOP, WAIT, RUN }

    private ResourcePolicy() {}

    public static Decision decide(long availableBytes) {
        if (availableBytes < STOP_BYTES) return Decision.STOP;
        if (availableBytes < WAIT_BYTES) return Decision.WAIT;
        return Decision.RUN;
    }

    public static boolean mayResume(long availableBytes) {
        return availableBytes >= RESUME_BYTES;
    }
}
