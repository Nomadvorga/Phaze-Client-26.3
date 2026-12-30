package vorga.phazeclient.api.system.hud;

/** Initializes the native26 registry component phase normally run by the game resource bootstrap. */
public final class HudTestBootstrap {
    private static boolean componentsBound;
    private HudTestBootstrap() {}
    public static void bindDefaultComponents() {
        if (componentsBound) return;
        var registries = net.minecraft.data.registries.VanillaRegistries.createWorldLookup();
        net.minecraft.core.registries.BuiltInRegistries.DATA_COMPONENT_INITIALIZERS.build(registries)
                .forEach(net.minecraft.core.component.DataComponentInitializers.PendingComponents::apply);
        componentsBound = true;
    }
}
