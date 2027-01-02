package com.science.gtnl.common.wireless;

import net.minecraft.util.ChatComponentTranslation;

import appeng.api.exceptions.FailedConnection;

public final class WirelessFailures {

    public static final String PREFIX = "item.gtnl.me_routing_terminal.reason.";

    private WirelessFailures() {}

    public interface Localized {

        String langKey();
    }

    static final class Argument extends IllegalArgumentException implements Localized {

        private final String langKey;

        Argument(String langKey, String message) {
            super(message);
            this.langKey = langKey;
        }

        @Override
        public String langKey() {
            return langKey;
        }
    }

    static final class State extends IllegalStateException implements Localized {

        private final String langKey;

        State(String langKey, String message) {
            super(message);
            this.langKey = langKey;
        }

        @Override
        public String langKey() {
            return langKey;
        }
    }

    public static IllegalArgumentException argument(String reason, String message) {
        return new Argument(PREFIX + reason, message);
    }

    public static IllegalStateException state(String reason, String message) {
        return new State(PREFIX + reason, message);
    }

    public static Object reason(Throwable failure) {
        if (failure instanceof Localized localized) return new ChatComponentTranslation(localized.langKey());
        if (failure instanceof PhysicalClusterTracker.ScanLimitException)
            return new ChatComponentTranslation(PREFIX + "too_large");
        if (failure instanceof FailedConnection
            && "Connection failed due to different security realms.".equals(failure.getMessage()))
            return new ChatComponentTranslation(PREFIX + "security");
        if (failure instanceof IllegalArgumentException
            && "This physical cluster is blocked or belongs to another frequency.".equals(failure.getMessage()))
            return new ChatComponentTranslation(PREFIX + "other_frequency");
        return failure.getMessage();
    }
}
