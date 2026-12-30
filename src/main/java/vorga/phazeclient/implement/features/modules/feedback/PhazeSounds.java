package vorga.phazeclient.implement.features.modules.feedback;

import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;

public final class PhazeSounds {
    public static final SoundEvent HEARTBEAT = SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath("phaze", "heartbeat"));
    public static final SoundEvent KILL_LASER = SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath("phaze", "kill_laser"));
    public static final SoundEvent KILL_DING = SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath("phaze", "kill_ding"));
    public static final SoundEvent KILL_DESTROY = SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath("phaze", "kill_destroy"));
    public static final SoundEvent KILL_HIT = SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath("phaze", "kill_hit"));
    public static final SoundEvent KILL_CRUNCH = SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath("phaze", "kill_crunch"));
    public static final SoundEvent KILL_POP = SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath("phaze", "kill_pop"));
    public static final SoundEvent PING = SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath("phaze", "ping"));
    public static final SoundEvent WAYPOINT = SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath("phaze", "waypoint"));

    private PhazeSounds() {}
}
