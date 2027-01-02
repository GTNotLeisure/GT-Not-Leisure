package com.science.gtnl.common.wireless;

import net.minecraft.util.ChatComponentTranslation;

import appeng.api.exceptions.SecurityConnectionException;

public class WirelessFailures {

    public static final String PREFIX = "item.gtnl.me_routing_terminal.reason.";

    private WirelessFailures() {}

    public interface Localized {

        String langKey();
    }

    public static class Argument extends IllegalArgumentException implements Localized {

        private final String langKey;

        private Argument(String langKey, String message) {
            super(message);
            this.langKey = langKey;
        }

        @Override
        public String langKey() {
            return langKey;
        }
    }

    public static class State extends IllegalStateException implements Localized {

        private final String langKey;

        private State(String langKey, String message) {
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
        if (failure instanceof SecurityConnectionException) return new ChatComponentTranslation(PREFIX + "security");
        return failure.getMessage();
    }
}
