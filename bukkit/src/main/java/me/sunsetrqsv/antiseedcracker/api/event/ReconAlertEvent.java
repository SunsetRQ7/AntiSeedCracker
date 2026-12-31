package me.sunsetrqsv.antiseedcracker.api.event;

import me.sunsetrqsv.antiseedcracker.listeners.StructureReconMonitor;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

import java.util.Objects;
import java.util.UUID;

/**
 * Fired synchronously on the player's owning Paper/Folia region thread when Recon Intelligence 2.0
 * classifies a player's sliding-window structure discovery pattern as {@code SUSPICIOUS}.
 *
 * <p>Cancelling this event suppresses the in-game staff broadcast, console warning, and audit-log
 * record. Stores only immutable primitive/value fields (no live Bukkit {@code Player} reference)
 * so downstream listeners can safely forward payloads to async Discord/webhook dispatchers.
 */
public final class ReconAlertEvent extends Event implements Cancellable {

    private static final HandlerList HANDLER_LIST = new HandlerList();

    private final UUID playerId;
    private final String playerName;
    private final String worldName;
    private final int windowSeconds;
    private final StructureReconMonitor.ReconEvaluation evaluation;
    private boolean cancelled;

    public ReconAlertEvent(
            UUID playerId,
            String playerName,
            String worldName,
            int windowSeconds,
            StructureReconMonitor.ReconEvaluation evaluation
    ) {
        super(false);
        this.playerId = Objects.requireNonNull(playerId, "playerId");
        this.playerName = Objects.requireNonNull(playerName, "playerName");
        this.worldName = Objects.requireNonNull(worldName, "worldName");
        this.evaluation = Objects.requireNonNull(evaluation, "evaluation");
        if (windowSeconds <= 0) {
            throw new IllegalArgumentException("windowSeconds must be positive, got: " + windowSeconds);
        }
        this.windowSeconds = windowSeconds;
    }

    public UUID getPlayerId() {
        return playerId;
    }

    public String getPlayerName() {
        return playerName;
    }

    public String getWorldName() {
        return worldName;
    }

    public int getWindowSeconds() {
        return windowSeconds;
    }

    public StructureReconMonitor.ReconEvaluation getEvaluation() {
        return evaluation;
    }

    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    @Override
    public void setCancelled(boolean cancel) {
        this.cancelled = cancel;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLER_LIST;
    }

    public static HandlerList getHandlerList() {
        return HANDLER_LIST;
    }
}
