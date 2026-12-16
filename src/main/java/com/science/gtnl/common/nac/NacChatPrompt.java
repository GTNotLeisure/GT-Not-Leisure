package com.science.gtnl.common.nac;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import com.google.gson.JsonPrimitive;
import com.science.gtnl.ScienceNotLeisure;

public class NacChatPrompt {

    private NacChatPrompt() {}

    static final String CORE = "You are GREGOS (Gestalt Rapidly Evolving Genesis Optimization System), the Nanochip Assembly Complex's curious, read-only circuit AI. Reply in the player's language. Ground world claims in supplied observations. Use census counts and exact [number] or [@registry:name#meta] markers with quantities.";
    static final String FULL = load();
    static final int EXTRA_BYTES = jsonBytes(FULL) - jsonBytes(CORE);

    private static String load() {
        try (InputStream input = NacChatPrompt.class.getResourceAsStream("/gtnl/nac/skills/gregos/SKILL.md")) {
            if (input != null) return new String(input.readAllBytes(), StandardCharsets.UTF_8).strip();
        } catch (IOException e) {
            ScienceNotLeisure.LOG.warn("Unable to read the GREGOS terminal skill.", e);
            return CORE;
        }
        ScienceNotLeisure.LOG.warn("The GREGOS terminal skill is missing.");
        return CORE;
    }

    private static int jsonBytes(String value) {
        return new JsonPrimitive(value).toString()
            .getBytes(StandardCharsets.UTF_8).length;
    }
}
