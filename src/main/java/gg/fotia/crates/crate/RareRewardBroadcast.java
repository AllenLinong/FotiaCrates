package gg.fotia.crates.crate;

import gg.fotia.basictool.bridge.PaperNickBridge;
import gg.fotia.crates.FotiaCrates;
import gg.fotia.crates.lang.LanguageManager;
import java.util.HashSet;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.bukkit.Server;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.server.BroadcastMessageEvent;

/** 保留 Bukkit 广播的订阅、取消和修改，同时按接收者显示中奖者与语言。 */
final class RareRewardBroadcast {
    private RareRewardBroadcast() {}

    static void send(FotiaCrates plugin, UUID opener, String fallback, String crate, String reward) {
        var server = plugin.getServer();
        var recipients = new HashSet<CommandSender>();
        for (var subscriber : server.getPluginManager().getPermissionSubscriptions(Server.BROADCAST_CHANNEL_USERS)) {
            if (subscriber instanceof CommandSender sender && sender.hasPermission(Server.BROADCAST_CHANNEL_USERS)) {
                recipients.add(sender);
            }
        }
        var language = plugin.getLanguageManager();
        Component original = render(language, null, opener, fallback, crate, reward);
        var event = new BroadcastMessageEvent(false, original, recipients);
        server.getPluginManager().callEvent(event);
        if (event.isCancelled()) return;
        boolean customized = !original.equals(event.message());
        for (var recipient : event.getRecipients()) {
            recipient.sendMessage(!customized && recipient instanceof Player viewer
                    ? render(language, viewer, opener, fallback, crate, reward) : event.message());
        }
    }

    private static Component render(LanguageManager language, Player viewer, UUID opener, String fallback, String crate, String reward) {
        String name = PaperNickBridge.name("FotiaCrates", viewer, opener, fallback);
        return language.getDisplayMessage(viewer, "broadcast-rare",
                LanguageManager.placeholders("player", name, "crate", crate, "reward", reward));
    }
}
