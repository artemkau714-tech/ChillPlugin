package ru.chillmine.bank;

import org.black_ixx.playerpoints.PlayerPoints;
import org.black_ixx.playerpoints.PlayerPointsAPI;

import java.util.UUID;

public final class PlayerPointsWallet implements PointsWallet {
    private final PlayerPointsAPI api;

    public PlayerPointsWallet() {
        this.api = PlayerPoints.getInstance().getAPI();
    }

    @Override
    public boolean give(UUID playerId, int amount) {
        return api.give(playerId, amount);
    }

    @Override
    public boolean take(UUID playerId, int amount) {
        return api.take(playerId, amount);
    }
}
