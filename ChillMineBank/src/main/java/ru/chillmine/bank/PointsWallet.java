package ru.chillmine.bank;

import java.util.UUID;

interface PointsWallet {
    boolean give(UUID playerId, int amount);

    boolean take(UUID playerId, int amount);
}
