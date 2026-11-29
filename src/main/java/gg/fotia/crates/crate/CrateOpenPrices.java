package gg.fotia.crates.crate;

import org.bukkit.configuration.ConfigurationSection;

import java.math.BigDecimal;
import java.util.EnumMap;
import java.util.Map;

/** 每项价格都是单抽价格；没有启用货币时沿用钥匙开箱。 */
public final class CrateOpenPrices {
    static final CrateOpenPrices KEYS_ONLY = new CrateOpenPrices(Map.of());

    public enum Currency {
        MONEY("money"), POINTS("points");

        private final String key;

        Currency(String key) { this.key = key; }
        public String key() { return key; }
    }

    public record Price(Currency currency, BigDecimal unit, boolean keyFallback) {
        public Price(Currency currency, BigDecimal unit) { this(currency, unit, true); }

        public BigDecimal total(int draws) {
            return unit.multiply(BigDecimal.valueOf(draws)).stripTrailingZeros();
        }
    }

    private final Map<Currency, Price> prices;

    private CrateOpenPrices(Map<Currency, Price> prices) {
        this.prices = Map.copyOf(prices);
    }

    public static CrateOpenPrices read(ConfigurationSection config) {
        Map<Currency, Price> prices = new EnumMap<>(Currency.class);
        if (config.contains("open-cost") && !config.isConfigurationSection("open-cost")) {
            throw new IllegalArgumentException("open-cost must contain money or points prices");
        }
        if (config.contains("open-cost.key-fallback") && !config.isBoolean("open-cost.key-fallback")) {
            throw new IllegalArgumentException("open-cost.key-fallback must be true or false");
        }
        boolean keyFallback = config.getBoolean("open-cost.key-fallback", true);
        for (Currency currency : Currency.values()) {
            String path = "open-cost." + currency.key();
            String raw = config.getString(path, "0");
            try {
                BigDecimal value = new BigDecimal(raw.trim()).stripTrailingZeros();
                if (value.signum() == 0) continue;
                if (value.signum() < 0 || !Double.isFinite(value.doubleValue()) || value.doubleValue() == 0) {
                    throw new ArithmeticException();
                }
                if (currency == Currency.POINTS) value.intValueExact();
                prices.put(currency, new Price(currency, value, keyFallback));
            } catch (NumberFormatException | ArithmeticException exception) {
                throw new IllegalArgumentException("Invalid " + path + ": " + raw, exception);
            }
        }
        return prices.isEmpty() ? KEYS_ONLY : new CrateOpenPrices(prices);
    }

    public boolean isPaid() { return !prices.isEmpty(); }

    public Price get(Currency currency) { return prices.get(currency); }

    boolean accepts(Price price) {
        return price == null ? !isPaid() : price.equals(get(price.currency()));
    }
}
