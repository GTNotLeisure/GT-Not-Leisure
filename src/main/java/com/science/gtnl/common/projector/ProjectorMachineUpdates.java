package com.science.gtnl.common.projector;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodHandles.Lookup;
import java.lang.invoke.MethodType;

import com.science.gtnl.ScienceNotLeisure;

import gregtech.GTMod;
import gregtech.api.threads.RunnableMachineUpdate;

// GT 5.09.54.279 moved this thread's machine update switch from static methods to a manager held by its proxy.
public class ProjectorMachineUpdates {

    private static final MethodHandle IS_ENABLED, SET_ENABLED;

    static {
        MethodHandle isEnabled = null, setEnabled = null;
        Lookup lookup = MethodHandles.publicLookup();
        MethodType getter = MethodType.methodType(boolean.class),
            setter = MethodType.methodType(void.class, boolean.class);
        try {
            isEnabled = lookup.findStatic(RunnableMachineUpdate.class, "isCurrentThreadEnabled", getter);
            setEnabled = lookup.findStatic(RunnableMachineUpdate.class, "setCurrentThreadEnabled", setter);
        } catch (ReflectiveOperationException e) {
            try {
                Object manager = GTMod.proxy.getClass()
                    .getMethod("getRunnableUpdateManager")
                    .invoke(GTMod.proxy);
                isEnabled = lookup.findVirtual(manager.getClass(), "isCurrentThreadEnabled", getter)
                    .bindTo(manager);
                setEnabled = lookup.findVirtual(manager.getClass(), "setCurrentThreadEnabled", setter)
                    .bindTo(manager);
            } catch (ReflectiveOperationException failure) {
                ScienceNotLeisure.LOG
                    .error("GregTech's machine update switch was not found; projector builds will be slower", failure);
            }
        }
        IS_ENABLED = setEnabled == null ? null : isEnabled;
        SET_ENABLED = isEnabled == null ? null : setEnabled;
    }

    private ProjectorMachineUpdates() {}

    public static boolean pause() {
        boolean before = true;
        if (IS_ENABLED == null) return before;
        try {
            before = (boolean) IS_ENABLED.invokeExact();
        } catch (Throwable e) {
            throw new IllegalStateException(e);
        }
        set(false);
        return before;
    }

    public static void resume(boolean before) {
        set(before);
    }

    private static void set(boolean enabled) {
        if (SET_ENABLED == null) return;
        try {
            SET_ENABLED.invokeExact(enabled);
        } catch (Throwable e) {
            throw new IllegalStateException(e);
        }
    }
}
