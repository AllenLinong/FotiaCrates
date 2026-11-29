package gg.fotia.crates.crate;

import gg.fotia.crates.FotiaCrates;
import gg.fotia.crates.lang.LanguageManager;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Coordinates batch reward confirmation, optional batch-aware animation and safe delivery.
 */
public final class MultiOpenService {

    private final FotiaCrates plugin;
    private final CrateOpenService crateOpenService;

    public MultiOpenService(FotiaCrates plugin, CrateOpenService crateOpenService) {
        this.plugin = plugin;
        this.crateOpenService = crateOpenService;
    }

    public void open(Player player, Crate crate, int amount, Location crateLocation, Runnable onComplete) {
        open(player, crate, amount, crateLocation, null, () -> {}, onComplete);
    }

    public void open(Player player, Crate crate, int amount, Location source, CrateOpenPrices.Price price,
                     Runnable onCommitted, Runnable onComplete) {
        var quote = price == null ? null : CratePayment.quote(plugin, player, price, amount,
                plugin.getKeyManager().getTotalKeysForCrate(player, crate.getId()));
        openConfirmed(player, crate, amount, source, quote, onCommitted, onComplete);
    }

    public void openConfirmed(Player player, Crate crate, int amount, Location source, CratePayment.Quote quote,
                              Runnable onCommitted, Runnable onComplete) {
        var price = quote == null ? null : quote.price();
        List<CrateOpenService.OpenAttempt> openAttempts = prepareRewards(player, crate, amount, price);
        if (openAttempts.isEmpty()) {
            onComplete.run();
            return;
        }

        Location crateLocation = source != null ? source : plugin.getParticleManager().resolveCrateLocation(player, crate);
        List<RewardResult> rewardResults = openAttempts.stream()
                .map(CrateOpenService.OpenAttempt::rewardResult)
                .toList();

        UUID playerUuid = player.getUniqueId();
        String playerName = gg.fotia.basictool.bridge.PaperNickBridge.name("FotiaCrates", player);
        Runnable finish = () -> crateOpenService.deliverRewardsSafely(playerUuid, playerName, crate,
                rewardResults, crateLocation, () -> {
                    Player current = plugin.getServer().getPlayer(playerUuid);
                    try {
                        if (plugin.isEnabled() && current != null && current.isOnline()
                                && crate.isMultiOpenAnimationEnabled() && rewardResults.size() > 1) {
                            plugin.getGuiManager().openMultiOpenResultGui(current, crate, rewardResults);
                        }
                    } finally {
                        onComplete.run();
                    }
                });

        // 合并提交：回滚时数据快照取首抽（整批开始前），物理钥匙退还取全批消耗并集
        crateOpenService.commitOpen(player, CrateOpenService.OpenAttempt.mergeForCommit(openAttempts), quote, () -> {
            try {
                onCommitted.run();
                if (amount > 1) {
                    plugin.getLanguageManager().send(player, "multi-open-start",
                            LanguageManager.placeholders("amount", String.valueOf(rewardResults.size())));
                    if (rewardResults.size() < amount) {
                        plugin.getLanguageManager().send(player, "multi-open-partial", LanguageManager.placeholders(
                                "actual", String.valueOf(rewardResults.size()), "requested", String.valueOf(amount)));
                    }
                }
            } finally {
                plugin.getCratePresentationManager().play(playerUuid, crate,
                        rewardResults.stream().map(RewardResult::getDisplayReward).toList(), crateLocation,
                        price != null && source != null, amount == 1 || MultiOpenAnimationPolicy.shouldPlayAnimation(
                                crate.isMultiOpenAnimationEnabled(), rewardResults.size()), finish);
            }
        }, onComplete);
    }

    private List<CrateOpenService.OpenAttempt> prepareRewards(Player player, Crate crate, int amount, CrateOpenPrices.Price price) {
        List<CrateOpenService.OpenAttempt> openAttempts = new ArrayList<>();
        if (!plugin.getAsyncPlayerDataManager().isReady(player.getUniqueId())) {
            crateOpenService.sendOpenFailure(player, crate, CrateOpenService.OpenFailureReason.PLAYER_DATA_PENDING);
            return openAttempts;
        }
        var batchSnapshot = plugin.getAsyncPlayerDataManager().snapshot(player.getUniqueId());
        MultiOpenPermissionContext permissionContext = crateOpenService.createSelectionContext(player, crate);
        for (int index = 0; index < amount; index++) {
            CrateOpenService.OpenAttempt openAttempt = crateOpenService.prepareOpen(
                    player, crate, permissionContext, batchSnapshot, price);
            if (!openAttempt.isSuccess()) {
                if (openAttempts.isEmpty()) {
                    crateOpenService.sendOpenFailure(player, crate, openAttempt.failureReason());
                }
                break;
            }
            openAttempts.add(openAttempt);
            permissionContext.recordAward(openAttempt.rewardResult());
        }
        return openAttempts;
    }
}
