package gg.fotia.crates.gui;

import gg.fotia.crates.crate.CratePayment;
import gg.fotia.crates.lang.LanguageManager;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

import java.util.List;

final class PaidDrawDisplay {
    static String cost(CratePayment.Quote quote, String currencyName, LanguageManager lang, Player player) {
        String payment = quote.amount().toPlainString() + " " + currencyName;
        if (quote.keyDraws() > 0) {
            String keys = lang.getRawMessage(player, "draw-key-cost").replace("{keys}", Integer.toString(quote.keyDraws()));
            payment = quote.paidDraws() == 0 ? keys : lang.getRawMessage(player, "draw-mixed-cost")
                    .replace("{payment}", payment).replace("{key_cost}", keys);
        }
        if (quote.missingKeys() > 0) return lang.getRawMessage(player, "draw-cost-shortfall")
                .replace("{payment}", payment).replace("{missing}", Integer.toString(quote.missingKeys()));
        return payment;
    }

    /** 旧版按钮把总价写成“金额 + 币名”。保留按钮样式和自定义说明，改用完整支付明细。 */
    static boolean upgradeLegacyTotals(ConfigurationSection config) {
        boolean changed = false;
        for (String group : List.of("icons", "items")) {
            var items = config.getConfigurationSection(group);
            if (items == null) continue;
            for (String name : items.getKeys(false)) {
                var item = items.getConfigurationSection(name);
                if (item == null) continue;
                String currency = switch (item.getString("action", "")) {
                    case "pay_money" -> "money";
                    case "pay_points" -> "points";
                    default -> null;
                };
                if (currency == null) continue;
                String path = group.equals("icons") ? "display.lore" : "lore";
                List<String> lore = item.getStringList(path);
                String old = "{" + currency + "_total} {currency-" + currency + "}";
                var updated = lore.stream().map(line -> line.replace(old, "{" + currency + "_payment}")).toList();
                if (!updated.equals(lore)) {
                    item.set(path, updated);
                    changed = true;
                }
            }
        }
        return changed;
    }
}
