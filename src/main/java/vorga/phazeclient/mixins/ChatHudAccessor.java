package vorga.phazeclient.mixins;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.client.gui.components.ChatComponent;

@Mixin(ChatComponent.class)
public interface ChatHudAccessor {

    @Accessor("allMessages")
    List<GuiMessage> phaze$getMessages();

    @Accessor("trimmedMessages")
    List<GuiMessage.Line> phaze$getVisibleMessages();

    @Accessor("recentChat")
    net.minecraft.util.ArrayListDeque<String> phaze$getMessageHistory();
}
