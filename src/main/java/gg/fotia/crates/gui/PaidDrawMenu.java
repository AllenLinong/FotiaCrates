package gg.fotia.crates.gui;

import gg.fotia.crates.FotiaCrates;
import gg.fotia.crates.crate.Crate;
import gg.fotia.crates.crate.CrateOpenPrices.Currency;
import gg.fotia.crates.crate.CrateOpenService;
import gg.fotia.crates.crate.CratePayment;
import gg.fotia.crates.crate.MultiOpenService;
import gg.fotia.crates.lang.LanguageManager;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** 一次菜单展示的抽数和实体宝箱位置，翻页时一起保留。 */
public record PaidDrawMenu(int draws, Location source, int ownedKeys, Map<Currency, CratePayment.Quote> quotes) {
    static final String CONFIG = "paid_open";
    private static final List<String> LABELS = List.of("draw-count", "draw-unit", "draw-total", "draw-switch", "draw-next",
            "draw-money", "draw-points", "currency-money", "currency-points", "draw-prev-page", "draw-next-page");

    public static PaidDrawMenu from(CrateGuiHolder holder) { return holder.getData(CONFIG); }

    static int maximum(Crate crate) { return crate.isMultiOpenEnabled() ? crate.getMultiOpenMax() : 1; }

    static PaidDrawMenu create(FotiaCrates plugin, Player player, Crate crate, int draws, Location source) {
        int keys = plugin.getKeyManager().getTotalKeysForCrate(player, crate.getId());
        Map<Currency, CratePayment.Quote> quotes = new EnumMap<>(Currency.class);
        for (Currency currency : Currency.values()) {
            var price = crate.getOpenPrices().get(currency);
            if (price != null) quotes.put(currency, CratePayment.quote(plugin, player, price, draws, keys));
        }
        return new PaidDrawMenu(draws, source, keys, Map.copyOf(quotes));
    }

    void placeholders(Map<String, String> values, Player player, Crate crate, LanguageManager lang) {
        values.put("{keys}", Integer.toString(ownedKeys));
        values.put("{draws}", Integer.toString(draws));
        values.put("{next_draws}", Integer.toString(draws == 1 ? maximum(crate) : 1));
        for (String key : LABELS) {
            values.put("{" + key + "}", lang.getRawMessage(player, key));
        }
        quotes.forEach((currency, quote) -> {
            String prefix = "{" + currency.key();
            String amount = quote.amount().toPlainString();
            values.put(prefix + "_unit}", quote.price().unit().toPlainString());
            values.put(prefix + "_total}", amount);
            String currencyName = values.get("{currency-" + currency.key() + "}");
            values.put(prefix + "_payment}", PaidDrawDisplay.cost(quote, currencyName, lang, player));
        });
    }

    void hideUnused(Inventory inventory, GuiConfig layout, Crate crate) {
        for (Currency currency : Currency.values()) {
            if (crate.getOpenPrices().get(currency) == null) {
                layout.getSlotsByAction("pay_" + currency.key()).forEach(inventory::clear);
            }
        }
        if (maximum(crate) <= 1) layout.getSlotsByAction("switch_draws").forEach(inventory::clear);
    }

    public boolean click(FotiaCrates plugin, Player player, CrateGuiHolder holder, String action, ClickType click,
                         CrateOpenService opening, MultiOpenService drawsService) {
        Currency currency = switch (action) {
            case "pay_money" -> Currency.MONEY;
            case "pay_points" -> Currency.POINTS;
            default -> null;
        };
        if (currency == null && !action.equals("switch_draws")) return false;
        if (click != ClickType.LEFT && click != ClickType.RIGHT) return true;
        Crate crate = holder.getCrate();
        var placed = source == null ? null : plugin.getCrateManager().getLocationAt(source);
        if (plugin.getCrateManager().getCrate(crate.getId()) != crate
                || (source != null && (placed == null || !crate.getId().equals(placed.getCrateId())))) {
            player.closeInventory();
            plugin.getLanguageManager().send(player, "payment-menu-changed");
            return true;
        }
        if (!opening.hasOpenPermission(player, crate)) {
            plugin.getLanguageManager().send(player, "no-permission");
            return true;
        }
        var sessions = plugin.getOpenSessionManager();
        var id = player.getUniqueId();
        if (sessions.isActive(id)) return true;
        if (currency == null) {
            plugin.getGuiManager().openPaidDraw(player, crate, draws == 1 ? maximum(crate) : 1, source, holder.getCurrentPage());
            return true;
        }
        var shown = quotes.get(currency);
        if (shown == null) return true;
        if (!plugin.getAsyncPlayerDataManager().isReady(id)) {
            plugin.getLanguageManager().send(player, "player-data-loading");
            return true;
        }
        int keys = shown.price().keyFallback() ? plugin.getKeyManager().getTotalKeysForCrate(player, crate.getId()) : 0;
        var current = CratePayment.quote(plugin, player, shown.price(), draws, keys);
        if (!shown.equals(current)) {
            plugin.getGuiManager().openPaidDraw(player, crate, draws, source, holder.getCurrentPage());
            plugin.getLanguageManager().send(player, "payment-quote-changed");
            return true;
        }
        if (current.failure() != null) {
            current.sendFailure(plugin, player);
            return true;
        }
        if (!sessions.tryBegin(id)) return true;
        try {
            drawsService.openConfirmed(player, crate, draws, source, current, () -> {
                if (player.isOnline() && player.getOpenInventory().getTopInventory().getHolder(false) == holder) {
                    player.closeInventory();
                }
            }, () -> sessions.finish(id));
        } catch (RuntimeException exception) {
            sessions.finish(id);
            throw exception;
        }
        return true;
    }
}
