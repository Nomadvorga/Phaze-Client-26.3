package vorga.phazeclient.mixins;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.client.gui.components.ChatComponent;

/**
 * Accessor mixin exposing the two private message-list fields of {@link ChatComponent}
 * to the {@code ChatHelper} module so it can collapse consecutive duplicates.
 */
@Mixin(ChatComponent.class)
public interface ChatHudAccessor {

    @Accessor("allMessages")
    List<GuiMessage> phaze$getMessages();

    @Accessor("trimmedMessages")
    List<GuiMessage.Line> phaze$getVisibleMessages();

    /**
     * Sent-message history (the strings recalled by Up/Down in the
     * chat input). Exposed so the Longer Chat History toggle can
     * proactively trim this buffer back down to the new cap when the
     * user disables the feature - vanilla only trims on the next
     * {@code addToMessageHistory}, which means a user with a 1000-
     * deep history would still see all 1000 entries until they sent
     * the next message.
     */
    @Accessor("recentChat")
    net.minecraft.util.ArrayListDeque<String> phaze$getMessageHistory();
}
