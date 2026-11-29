package gg.fotia.crates.crate;

import gg.fotia.crates.FotiaCrates;
import gg.fotia.crates.lang.LanguageManager;
import net.milkbowl.vault.economy.Economy;
import org.black_ixx.playerpoints.PlayerPoints;
import org.black_ixx.playerpoints.PlayerPointsAPI;
import org.bukkit.entity.Player;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.logging.Level;

/** 菜单和结算共用同一份报价；余额只按可支付的整抽次数计算。 */
public final class CratePayment {
    public record Quote(CrateOpenPrices.Price price, int paidDraws, int keyDraws, int missingKeys, String failure) {
        public BigDecimal amount() { return price.total(paidDraws); }

        public void sendFailure(FotiaCrates plugin, Player player) {
            sendFailure(plugin, player, failure, paidDraws);
        }

        void sendFailure(FotiaCrates plugin, Player player, String reason, int currencyDraws) {
            var lang = plugin.getLanguageManager();
            lang.send(player, reason, LanguageManager.placeholders("amount", price.total(currencyDraws).toPlainString(),
                    "currency", lang.getRawMessage(player, "currency-" + price.currency().key()),
                    "keys", Integer.toString(keyDraws), "missing", Integer.toString(missingKeys)));
        }
    }

    public static Quote quote(FotiaCrates plugin, Player player, CrateOpenPrices.Price price, int draws, int ownedKeys) {
        try {
            Wallet wallet = wallet(plugin, player, price.currency());
            int funded = 0;
            if (wallet != null) {
                BigDecimal total = price.total(draws);
                if (!wallet.supports(price.keyFallback() ? price.unit() : total)) {
                    return new Quote(price, draws, 0, 0, "payment-invalid-amount");
                }
                BigDecimal balance = wallet.balance().max(BigDecimal.ZERO);
                funded = balance.compareTo(total) >= 0 ? draws : balance.divideToIntegralValue(price.unit()).intValueExact();
            }
            if (funded == draws) return new Quote(price, draws, 0, 0, null);
            if (!price.keyFallback()) {
                return new Quote(price, draws, 0, 0, wallet == null ? "payment-unavailable" : "payment-insufficient");
            }
            int keys = draws - funded;
            int missing = Math.max(0, keys - ownedKeys);
            String failure = missing == 0 ? null : wallet == null ? "payment-unavailable-keys" : "payment-shortfall";
            return new Quote(price, funded, keys, missing, failure);
        } catch (RuntimeException | LinkageError exception) {
            plugin.getLogger().log(Level.WARNING, "Could not read " + price.currency().key() + " balance for " + player.getUniqueId(), exception);
            return new Quote(price, draws, 0, 0, "payment-failed");
        }
    }

    record Debit(String failure, BooleanSupplier refund) {
        static Debit failed(String message) { return new Debit(message, null); }
        static Debit paid(BooleanSupplier refund) { return new Debit(null, refund); }

        void refund(FotiaCrates plugin, UUID playerId, CrateOpenPrices.Price price, int draws) {
            String error = "Could not refund " + price.total(draws).toPlainString() + " "
                    + price.currency().key() + " to " + playerId;
            try {
                if (!refund.getAsBoolean()) plugin.getLogger().severe(error);
            } catch (RuntimeException | LinkageError exception) {
                plugin.getLogger().log(Level.SEVERE, error, exception);
            }
        }
    }

    static Debit withdraw(FotiaCrates plugin, Player player, CrateOpenPrices.Price price, int draws) {
        BigDecimal total = price.total(draws);
        try {
            Wallet wallet = wallet(plugin, player, price.currency());
            if (wallet == null) return Debit.failed("payment-unavailable");
            if (!wallet.supports(total)) return Debit.failed("payment-invalid-amount");
            if (wallet.balance().compareTo(total) < 0) return Debit.failed("payment-insufficient");
            if (!wallet.take(total)) return Debit.failed("payment-failed");
            return Debit.paid(() -> wallet.refund(total));
        } catch (RuntimeException | LinkageError exception) {
            plugin.getLogger().log(Level.WARNING, "Could not charge " + player.getUniqueId()
                    + " " + total.toPlainString() + " " + price.currency().key(), exception);
            return Debit.failed("payment-failed");
        }
    }

    private interface Wallet {
        BigDecimal balance();
        boolean supports(BigDecimal total);
        boolean take(BigDecimal total);
        boolean refund(BigDecimal total);
    }

    private static Wallet wallet(FotiaCrates plugin, Player player, CrateOpenPrices.Currency currency) {
        var plugins = plugin.getServer().getPluginManager();
        return switch (currency) {
            case MONEY -> plugins.isPluginEnabled("Vault") ? VaultAccount.find(plugin, player) : null;
            case POINTS -> plugins.isPluginEnabled("PlayerPoints") ? PointsAccount.find(player.getUniqueId()) : null;
        };
    }

    private record VaultAccount(Economy economy, Player player) implements Wallet {
        static Wallet find(FotiaCrates plugin, Player player) {
            var registration = plugin.getServer().getServicesManager().getRegistration(Economy.class);
            return registration == null ? null : new VaultAccount(registration.getProvider(), player);
        }

        public BigDecimal balance() { return BigDecimal.valueOf(economy.getBalance(player)); }

        public boolean supports(BigDecimal total) {
            int digits = economy.fractionalDigits();
            return Double.isFinite(total.doubleValue()) && (digits < 0 || total.stripTrailingZeros().scale() <= digits);
        }

        public boolean take(BigDecimal total) {
            double amount = total.doubleValue();
            return economy.has(player, amount) && economy.withdrawPlayer(player, amount).transactionSuccess();
        }

        public boolean refund(BigDecimal total) { return economy.depositPlayer(player, total.doubleValue()).transactionSuccess(); }
    }

    private record PointsAccount(PlayerPointsAPI points, UUID playerId) implements Wallet {
        static Wallet find(UUID playerId) {
            return new PointsAccount(PlayerPoints.getInstance().getAPI(), playerId);
        }

        public BigDecimal balance() { return BigDecimal.valueOf(points.look(playerId)); }
        public boolean supports(BigDecimal total) { return total.compareTo(BigDecimal.valueOf(Integer.MAX_VALUE)) <= 0; }
        public boolean take(BigDecimal total) { return points.take(playerId, total.intValueExact()); }
        public boolean refund(BigDecimal total) { return points.give(playerId, total.intValueExact()); }
    }
}
