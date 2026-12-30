package vorga.phazeclient.api.system.hud;

import net.minecraft.client.multiplayer.chat.GuiMessage;

public interface ChatAnimationFrameAccess {
    void phaze$tickAnimationFrame();

    boolean phaze$shouldShiftChatLine(GuiMessage.Line line);

    boolean phaze$isLatestChatLine(GuiMessage.Line line);

    float phaze$getChatFrameDx();

    float phaze$getChatFrameDy();

    boolean phaze$shouldDrawChatBadge(GuiMessage.Line line);

    boolean phaze$isCodeBadge(GuiMessage.Line line);
}
